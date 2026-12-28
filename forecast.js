/* Forecast: can this month's Pay myself stay untouched until payday?

   A small budget for the rest of the current payday cycle (today until the 20th of
   next month, the latest payday). Column G's Remaining is the money there is, Pay
   myself already set aside. From it come:
   - bills and subscriptions still to pay (amounts editable, defaults from the sheet);
   - monthly essentials (laundry, grooming and any you add), predicted from
     past months and editable;
   - InDrive, at your low, average or high rate from past months;
   - and either a shopping cap, leaving the food budget, or a food cap, leaving the
     shopping budget. The cap is yours to set; there is no default.
   Advances to Touheed or Mama come out of Pay myself, not this budget, and come back
   at the next payday, when that much less is owed.
   Inputs are kept in this browser. */
var Forecast=(function(){
  var L=window.Ledger,esc=L.esc,fmt=L.fmt,fmtS=L.fmtS,K=Viz.kfmt,DAY=Logic.DAY,MON=Logic.MON;
  function $(s,r){return (r||document).querySelector(s);}
  function $$(s,r){return Array.prototype.slice.call((r||document).querySelectorAll(s));}
  var KEY='ledger.forecast.v3';
  var PEOPLE=[{key:'touheed',label:'Touheed',what:'transport fee',fee:27000},{key:'mama',label:'Mama',what:'groceries',fee:35000}];
  var RIDE_HALF=60,RIDE_DISP=0.5,RIDE_SIMS=4000;
  var ESS=[
    {k:'laundry',t:'Laundry',cat:'laundry',re:/laund|laubdry|dry ?clean/},
    {k:'groom',t:'Grooming and toiletries',cat:'toiletries',re:/razor|blade|gill?ett?e|gellete|shav|groom|deod|shampoo|haircut|body ?wash|tooth|oral ?max/}
  ];
  var BILL_RE=/claude|internet|amazon|youtube|netflix|subscri/;

  // ---------------------------------------------------------------- saved inputs
  var st=null;
  function load(){
    if(st) return st;
    try{st=JSON.parse(localStorage.getItem(KEY)||'null');}catch(e){st=null;}
    if(!st||typeof st!=='object') st={};
    st.bills=st.bills||{};st.adv=st.adv||{};st.fees=st.fees||{};st.ess=st.ess||{};
    return st;
  }
  function save(){try{localStorage.setItem(KEY,JSON.stringify(st));}catch(e){}}
  // a typed amount; null when the box is empty
  function amt(v){if(String(v==null?'':v).trim()==='') return null;var n=Logic.num(v);return n==null||!isFinite(n)?null:Math.max(0,Math.round(n));}
  function r100(x){return Math.round(x/100)*100;}
  function fmtDay(n){var d=new Date(n*DAY);return d.getUTCDate()+' '+MON[d.getUTCMonth()];}
  function mean(a){return a.length?a.reduce(function(s,x){return s+x;},0)/a.length:0;}

  // ---------------------------------------------------------------- history
  // What each closed cycle spent on food, shopping, InDrive and each essential.
  function history(cyc,rides){
    var out=[];
    for(var i=Math.max(0,cyc.length-7);i<cyc.length-1;i++){
      var c=cyc[i],len=cyc[i+1].start-c.start;
      if(len<14) continue;
      var h={name:c.name,len:len,food:0,shop:0,untracked:0,ride:rides[i].total,rides:rides[i].count,ess:{},lumps:[],fi:{},si:{},logged:{}};
      ESS.forEach(function(e){h.ess[e.k]=0;});
      c.tx.forEach(function(t){
        if(t.day!=null) h.logged[t.day]=1;
        if(!(t.amt>0)) return;
        var cat=t.cat,s=(t.name+' '+t.desc).toLowerCase();
        var nm=t.name.trim().toLowerCase(),add=function(m){var e=m[nm]||(m[nm]={name:t.name.trim(),amt:0,n:0});e.amt+=t.amt;e.n++;};
        if(cat==='food'){h.food+=t.amt;add(h.fi);return;}
        if(cat==='shopping'){h.shop+=t.amt;add(h.si);return;}
        if(cat==='untracked'){h.untracked+=t.amt;return;}
        // not everyday spending: savings, money moved, Touheed, Mama, renovation, bills, rides
        if(/^(savings|transfer|influx|loaned|family\/home|renovation)$/.test(cat)) return;
        if(/tou?heed|tohid|\bmama\b|advance pay|\btransport\b/.test(s)||BILL_RE.test(s)||cat==='bills & subscriptions') return;
        if(cat==='indrive'||cat==='transport') return;
        var e=ESS.find(function(x){return x.cat===cat;})||ESS.find(function(x){return x.re.test(s);});
        if(e) h.ess[e.k]+=t.amt;
        // one-off buys of 10,000 or more (an oven, a course), for the savings outlook
        else if(t.amt>=10000) h.lumps.push(t.amt);
      });
      // everyday spending the outlook scales month to month
      h.vari=h.food+h.shop+h.ride+ESS.reduce(function(a,e){return a+h.ess[e.k];},0);
      out.push(h);
    }
    return out;
  }
  function perDay(h,f){return mean(h.map(function(x){return f(x)/x.len;}));}
  /* InDrive for the next n days, from your whole ride record since `from`.
     Rides come in clumps, so the unit is a ride day: how often you have one (ride days per
     calendar day) and what a ride day costs. Both are weighted by age, halving every 60 days,
     so recent habits count most and old ones fade out. The number of ride days ahead is a
     Poisson count whose rate itself wobbles (a busy or quiet stretch, variance 0.5), and each
     ride day costs one of your past ride days, picked by the same weights. 4000 runs of that;
     the answer is the middle one, the amount you are as likely to go over as to stay under.
     Backtested on every day from June to October 2026: off by about 1,300 on average (rides are
     lumpy, no method did much better) and about 230 too high overall, against 350 for the old
     blend of this cycle's pace and monthly averages. */
  function ridePredict(all,from,start,n,seed){
    var byDay={};
    Logic.rides([{tx:all}])[0].list.forEach(function(r){if(r.day!=null) byDay[r.day]=(byDay[r.day]||0)+r.amt;});
    var N=0,K=0,A=0,amts=[],cum=[];
    for(var d=from;d<start;d++){
      var w=Math.pow(0.5,(start-d)/RIDE_HALF);N+=w;
      if(byDay[d]){K+=w;A+=w*byDay[d];amts.push(byDay[d]);cum.push(K);}
    }
    var rate=N?K/N:0,perDay=K?A/K:0,mu=rate*n,out=[];
    if(!amts.length||n<=0) return {amt:0,rate:rate,perDay:perDay,days:n,rideDays:mu,mean:0};
    var r=rng(seed),sh=1/RIDE_DISP;
    for(var s=0;s<RIDE_SIMS;s++){
      var g=0;for(var j=0;j<sh;j++) g-=Math.log(1-r());
      var m=mu*g/sh,L=Math.exp(-m),k=0,p=r(),tot=0;
      while(p>L){k++;p*=r();}
      for(var j2=0;j2<k;j2++){
        var u=r()*K,lo=0,hi=cum.length-1;
        while(lo<hi){var mid=(lo+hi)>>1;if(cum[mid]<u) lo=mid+1; else hi=mid;}
        tot+=amts[lo];
      }
      out.push(tot);
    }
    out.sort(function(a,b){return a-b;});
    return {amt:out[out.length>>1],rate:rate,perDay:perDay,days:n,rideDays:mu,mean:mu*perDay};
  }

  // ---------------------------------------------------------------- model
  function paydayAfter(p,today){
    var d=new Date(p.start*DAY),y=d.getUTCFullYear(),m=d.getUTCMonth()+1;
    var pay=Math.round(Date.UTC(y,m,Logic.PAYDAY_DOM)/DAY);
    while(pay<=today){m++;pay=Math.round(Date.UTC(y,m,Logic.PAYDAY_DOM)/DAY);}
    return pay;
  }
  function model(M){
    var cyc=Logic.cyclePeriods(M.parsed,M.today);
    if(!cyc.length) return {msg:'No payday cycles in the Tracking tab yet.'};
    var i=cyc.length-1,cur=cyc[i];
    if(!cur.bal) return {msg:'This needs the Remaining row in column G of '+cur.name+'.'};
    var pay=paydayAfter(cur,M.today),days=Math.max(1,pay-Math.max(M.today,cur.start));
    if(pay-cur.start>45) return {msg:'Payday has passed. Add the new month to the sheet to see its forecast.'};
    var s=load(),id=String(cur.start);
    var h=history(cyc,Logic.rides(cyc));
    if(!h.length) return {msg:'Not enough history yet: the forecast needs at least one full month of entries.'};
    var saved=cur.tx.filter(function(t){return t.cat==='savings';}).reduce(function(a,t){return a+t.amt;},0);
    var sub=Logic.subscriptions(cyc,i),bs=s.bills[id]||{};
    var bills=sub.rows.map(function(r){
      var o=bs[r.key]||{};
      return {key:r.key,label:r.label,paid:r.status==='paid',when:r.when,
        amt:o.amt!=null?o.amt:Math.round(r.amount),on:o.on!=null?o.on:r.status!=='paid'};
    });
    (bs._extra||[]).forEach(function(x,j){bills.push({key:'x'+j,label:x.label||'',extra:true,amt:x.amt||0,on:true});});
    var ess=ESS.map(function(e){
      var d=r100(perDay(h,function(x){return x.ess[e.k];})*days);
      // already spent on it this cycle, by its category or, for older rows, by name
      var spent=cur.tx.reduce(function(a,t){
        if(!(t.amt>0)||/^(savings|transfer|influx|loaned)$/.test(t.cat)) return a;
        return a+(t.cat===e.cat||e.re.test((t.name+' '+t.desc).toLowerCase())?t.amt:0);
      },0);
      return {key:e.k,label:e.t,def:d,amt:s.ess[e.k]!=null?s.ess[e.k]:d,spent:spent,
        months:h.filter(function(x){return x.ess[e.k]>0;}).length};
    });
    (s.essExtra||[]).forEach(function(x,j){ess.push({key:'x'+j,label:x.label||'',extra:true,amt:x.amt||0});});
    var past=cyc.map(function(c){
      return {day:c.start,full:c.name,label:c.name.slice(0,3),saved:c.tx.filter(function(t){return t.cat==='savings';}).reduce(function(a,t){return a+t.amt;},0)};
    }).filter(function(p){return p.saved>0;});
    var prevId=i>0?String(cyc[i-1].start):null;
    // food per day, for the daily chart and for what is already spent this cycle and today
    var fd={},fi={},logged={},today=M.today,soFar=0;
    M.all.forEach(function(t){
      if(t.day==null) return;
      logged[t.day]=true;
      if(t.cat==='food'&&t.amt>0){fd[t.day]=(fd[t.day]||0)+t.amt;(fi[t.day]=fi[t.day]||[]).push(t.name+' '+K(t.amt));}
    });
    for(var dd=cur.start;dd<=today;dd++) soFar+=fd[dd]||0;
    var food={byDay:fd,items:fi,logged:logged,today:fd[today]||0,soFar:soFar,passed:Math.max(0,today-cur.start),now:today};
    food.cycles=cyc.slice(0,i).map(function(c,j){var end=cyc[j+1].start-1,f=0;for(var d0=c.start;d0<=end;d0++) f+=fd[d0]||0;return {key:String(c.start),name:c.name,start:c.start,end:end,food:f};}).filter(function(c){return c.food>0;}).reverse();
    /* InDrive from now to the day before payday. Rides already taken are out of Remaining;
       when today already has a ride logged, today counts as done and the estimate starts tomorrow. */
    var rc=Logic.rides(cyc)[i],from=cyc[Math.max(0,i-6)].start;
    var rodeToday=rc.list.some(function(r){return r.day===today;}),rs=Math.max(today,cur.start)+(rodeToday?1:0);
    var ride=ridePredict(M.all,from,rs,pay-rs,cur.start);
    ride.month=ridePredict(M.all,from,rs,Math.round(MDAYS),cur.start+1).amt;
    var rideNow={total:rc.total,count:rc.count,today:rodeToday,from:rs};
    return {food:food,past:past,cur:cur,id:id,prev:i>0?cyc[i-1]:null,prevAdv:prevId?s.adv[prevId]||null:null,days:days,pay:pay,lastDay:pay-1,
      remaining:cur.bal.remaining,saved:saved,bills:bills,ess:ess,hist:h,ride:ride,rideNow:rideNow,
      usual:{food:perDay(h,function(x){return x.food;}),shop:perDay(h,function(x){return x.shop;})}};
  }
  function onlyBtn(){var s=load();return '<button type="button" class="btn sm fp-only" data-onlyfood aria-pressed="'+(s.onlyFood===true&&s.mode!=='shop')+'"'+(s.mode==='shop'?' hidden':'')+' title="Only bills come off Remaining; essentials, InDrive and the shopping cap are left out">Only food</button>';}
  function inputs(R){
    var s=load();
    return {mode:s.mode==='shop'?'shop':'food',onlyFood:s.onlyFood===true,
      shopCap:s.shopCap!=null?s.shopCap:null,foodCap:s.foodCap!=null?s.foodCap:null,
      adv:s.adv[R.id]||{},fees:s.fees};
  }
  // the whole budget, from Remaining down to what food (or shopping) can use
  // only: predicting food with essentials, InDrive and the shopping cap left out (bills still come off)
  function compute(R,I,only){
    only=only&&I.mode==='food';
    var bills=R.bills.reduce(function(a,b){return a+(b.on?b.amt:0);},0);
    var ess=only?0:R.ess.reduce(function(a,e){return a+(e.amt||0);},0);
    var ride=only?0:r100(R.ride.amt);
    var advIn=0,adv=0;
    PEOPLE.forEach(function(p){var a=I.adv[p.key]||{};adv+=a.amt||0;if(a.logged) advIn+=a.amt||0;});
    // an advance already logged in the sheet lowered Remaining, but it is paid out of Pay myself
    var money=R.remaining+advIn,base=money-bills-ess-ride;
    var cap=only?0:I.mode==='food'?I.shopCap:I.foodCap,ft=R.food.today;
    // a food cap covers the days left, today included, and today's logged food is already out of Remaining
    var need=cap==null?null:I.mode==='food'?cap:Math.max(0,cap-ft);
    var left=need==null?null:base-need;
    var dayLimit=I.mode==='food'?(left==null?null:(left+ft)/R.days):(cap==null?null:cap/R.days);
    /* when the budget overflows, the shortfall comes out of Pay myself: what Pay myself should be lowered to.
       Food still has to be paid for, so in food mode the shortfall also covers your usual food for the days left
       (less what today already has); shopping can wait, so in shopping mode only the overflow counts. */
    var foodNeed=I.mode==='food'?Math.max(0,R.usual.food*R.days-ft):0;
    var short=left==null?0:Math.max(0,foodNeed-left,-left);
    var rec=short>0?Math.floor((R.saved-short)/100)*100:R.saved;
    return {only:only,need:need,dayLimit:dayLimit,foodToday:ft,money:money,advIn:advIn,adv:adv,bills:bills,ess:ess,ride:ride,base:base,cap:cap,left:left,kept:R.saved,rec:rec,short:short,foodNeed:foodNeed};
  }

  // ---------------------------------------------------------------- view
  var R=null;
  function money(v,cls,ph){
    return '<span class="fp-in'+(cls?' '+cls:'')+'"><span>Rs</span><input class="inline" inputmode="numeric" enterkeyhint="done" autocomplete="off" value="'+
      (v==null?'':esc(Math.round(v).toLocaleString('en-US')))+'"'+(ph?' placeholder="'+esc(ph)+'"':'')+'></span>';
  }
  function itemRow(kind,x,sub,check){
    return '<div class="fp-row'+(check&&!x.on?' off':'')+'" data-'+kind+'="'+esc(x.key)+'">'+
      (check?'<label class="fp-chk"><input type="checkbox"'+(x.on?' checked':'')+' aria-label="Still to pay"></label>':'')+
      '<div class="fp-name">'+(x.extra?'<input class="inline fp-lbl" value="'+esc(x.label)+'" placeholder="Name" aria-label="Name">':esc(x.label))+
        '<small>'+sub+'</small></div>'+money(x.amt)+(x.extra?'<button type="button" class="x fp-del" aria-label="Remove">&times;</button>':'')+'</div>';
  }
  // food per past month, with a line for the cap (or the predicted budget)
  function foodChart(){
    var h=R.hist,mx=Math.max.apply(null,h.map(function(x){return x.food;}).concat([1]))*1.18;
    var bars=h.map(function(x){
      var pct=x.food/mx*100,note=x.untracked>=3000?'\n'+fmt(x.untracked)+' logged as untracked that month, some of it food':'';
      return '<div class="fc-bar" data-tip="'+esc(x.name+'\nFood '+fmt(x.food)+'\n'+x.len+' days \u00b7 '+fmt(x.food/x.len)+' a day'+note)+'">'+
        '<span class="fc-v" style="bottom:'+pct.toFixed(1)+'%">'+esc(K(x.food))+'</span><i style="height:'+pct.toFixed(1)+'%"'+(note?' class="part"':'')+'></i></div>';
    }).join('');
    var axis=h.map(function(x){return '<span>'+esc(x.name.slice(0,3))+'<small>'+x.len+' days</small></span>';}).join('');
    return '<div class="fc-chart" id="fp-fchart" data-max="'+mx+'"><div class="fc-plot">'+bars+
      '<div class="fc-cap" id="fp-capline" hidden><span></span></div></div><div class="fc-axis">'+axis+'</div></div>'+
      '<div class="legend sm"><span><i class="sw c1"></i>Food each month</span><span><i class="sw fc-capsw"></i><span id="fp-capleg">Your cap</span></span></div>';
  }
  function view(M,ui){
    ui0=ui;
    R=model(M);
    if(R.msg) return '<section class="pnl"><div class="pnl-b"><div class="empty">'+esc(R.msg)+(/payday has passed/i.test(R.msg)?'<p><button type="button" class="btn primary" data-open-cycle>Start the new pay cycle</button></p>':'')+'</div></div></section>';
    var I=inputs(R),until=fmtDay(R.lastDay),foodMode=I.mode==='food',d=R.days;
    var usualFood=r100(R.usual.food*d),usualShop=r100(R.usual.shop*d);
    var bills=R.bills.map(function(b){
      return itemRow('bill',b,b.paid?'paid'+(b.when!=null?' '+esc(fmtDay(b.when)):'')+' · already out of Remaining':b.extra?'added by you':'due'+(b.when!=null?' '+esc(fmtDay(b.when)):''),true);
    }).join('');
    var ess=R.ess.map(function(e){
      return itemRow('ess',e,e.extra?'added by you':'<b class="fp-spent">'+(e.spent?esc(fmt(e.spent))+' spent':'nothing spent')+' this cycle</b> · usually '+esc(fmt(e.def))+' for the days left'+(e.months<R.hist.length?' · in '+e.months+' of '+R.hist.length+' months':''));
    }).join('');
    var RP=R.ride,rd=RP.days,rideBig='<div class="fp-pred"><b>'+esc(fmt(r100(RP.amt)))+'</b><span>most likely on InDrive in the '+rd+' day'+(rd===1?'':'s')+' to payday'+
      (R.rideNow.today?' (from tomorrow, today’s rides are logged)':'')+'</span></div>';
    var rhist=R.hist.map(function(x){return '<span>'+esc(x.name.slice(0,3))+' <b>'+esc(fmt(x.ride))+'</b></span>';}).join('')+
      '<span class="fp-now">'+esc(R.cur.name.slice(0,3))+' so far <b>'+esc(fmt(R.rideNow.total))+'</b></span>';
    var shist=R.hist.map(function(x){return '<span>'+esc(x.name.slice(0,3))+' <b>'+esc(fmt(x.shop))+'</b></span>';}).join('');
    var adv=PEOPLE.map(function(p){
      var a=I.adv[p.key]||{},fee=I.fees[p.key]!=null?I.fees[p.key]:p.fee;
      return '<div class="fp-adv" data-adv="'+p.key+'">'+
        '<div class="fp-name">'+esc(p.label)+'<small>'+esc(p.what)+'</small></div>'+
        '<div class="fld"><span class="lbl">Usual payment</span>'+money(fee,'fp-fee')+'</div>'+
        '<div class="fld"><span class="lbl">Advance this month</span>'+money(a.amt||0,'fp-amt')+'</div>'+
        '<label class="fp-logged"><input type="checkbox"'+(a.logged?' checked':'')+'> Already logged in the sheet</label>'+
        '<p class="fp-next" data-next="'+p.key+'"></p></div>';
    }).join('');
    var prev='';
    if(R.prevAdv){
      prev=PEOPLE.map(function(p){var a=R.prevAdv[p.key];if(!a||!a.amt) return '';
        var fee=I.fees[p.key]!=null?I.fees[p.key]:p.fee;
        return '<li>'+esc(p.label)+' got '+esc(fmt(a.amt))+' in advance in '+esc(R.prev.name)+', so this payday’s '+esc(p.what)+' was '+esc(fmt(Math.max(0,fee-a.amt)))+' instead of '+esc(fmt(fee))+'.</li>';}).join('');
      if(prev) prev='<ul class="fp-prev">'+prev+'</ul>';
    }
    var capBox=function(which,usual){
      var cap=I[which+'Cap'],food=which==='food';
      return '<div class="fp-cap" data-cap="'+which+'"><div class="fld"><span class="lbl">'+(food?'Food':'Your shopping')+' cap until '+esc(until)+' <em>required</em></span>'+
        money(cap,'fp-total','Enter a cap')+'</div>'+
        '<button type="button" class="btn sm fp-use" data-use="'+usual+'">Use my usual, '+esc(fmt(usual))+'</button>'+
        '<p class="fp-capd" data-capd="'+which+'"></p></div>';
    };
    var result=function(which){return '<div class="fp-pred"><span class="lbl">Predicted '+(which==='food'?'food':'shopping')+' budget</span><b id="fp-pred"></b><small id="fp-pred-d"></small></div>';};
    return '<div class="plan" id="fp">'+cycAsk(M)+cfPrompt()+
      '<div class="fp-toprow">'+
      '<section class="pnl m-hero fp-hero" id="fp-hero"><div class="pnl-b">'+
        '<div class="fp-top"><div class="m-q">Can your Pay myself of <b>'+esc(fmt(R.saved))+'</b> stay untouched until '+esc(until)+'?</div>'+
          '<div class="fp-mode"><span class="lbl">Predict</span><div class="seg" role="group" aria-label="What to predict"><button type="button" data-pmode="food" aria-pressed="'+foodMode+'">Food</button><button type="button" data-pmode="shop" aria-pressed="'+!foodMode+'">Shopping</button></div>'+onlyBtn()+'</div></div>'+
        '<div class="m-v"><span class="m-pill"><b id="fp-icon"></b><span id="fp-word"></span></span></div>'+
        '<div class="m-k" id="fp-ans-k"></div><div class="m-big" id="fp-ans"></div>'+
        '<p class="m-lead" id="fp-lead"></p>'+
        '<dl class="ledger fp-sum" id="fp-sum"></dl>'+
      '</div></section>'+
      ui.pnl('fp-daily','Food per day','what you spent each day','<div class="fd-stats" id="fd-stats"></div><div class="fd-chart" id="fd-chart"></div>'+
        '<div class="legend sm fd-leg"><span><i class="sw c1"></i>Food spent</span><span><i class="sw fd-usesw"></i>Your usual</span><span><i class="sw fd-ghostsw"></i>Compared cycle, same day</span></div>',
        {cls:'',tools:onlyBtn()+fcmpPick()+'<div class="seg sm" role="group" aria-label="Days shown"><button type="button" data-frange="cycle" aria-pressed="'+(load().frange!=='60')+'">This cycle</button><button type="button" data-frange="60" aria-pressed="'+(load().frange==='60')+'">Last 60 days</button></div>'})+
      '</div>'+
      // two columns that stack on their own, so a short card leaves no gap beside a tall one
      '<div class="fp-grid"><div class="fp-col">'+
      ui.pnl('fp-food','Food','what you spent each month',
        (foodMode?result('food'):capBox('food',usualFood))+foodChart()+
        '<p class="fc-note">You usually spend about '+esc(fmt(usualFood))+' on food in the time left until payday. Lighter bars are months with untracked catch-up rows, so they were really higher.</p>',{cls:''})+
      ui.pnl('fp-bills','Bills and subscriptions','tick the ones still to pay',bills+
        '<div class="fp-foot"><button type="button" class="btn sm" data-add="bill">+ Add bill</button><span class="fp-tot">Still to pay <b id="fp-bills-t"></b></span></div>',{cls:''})+
      ui.pnl('fp-ride','InDrive','predicted from your ride record',rideBig+'<div class="fp-hist">'+rhist+'</div>'+
        '<p class="fc-note">Lately you take InDrive on about '+(RP.rate*7).toFixed(1)+' days a week, and a ride day costs about '+esc(fmt(r100(RP.perDay)))+'. Recent weeks count most: a ride from two months ago counts half as much as one today. The figure is the middle of 4000 simulated stretches to payday, so you are as likely to spend less as more. Rides already taken this cycle are out of Remaining.</p>',{cls:''})+
      '</div><div class="fp-col">'+
      ui.pnl('fp-shop','Shopping and outfits','clothes, perfume, gifts, gadgets',
        (foodMode?capBox('shop',usualShop):result('shop'))+
        '<div class="fp-hist">'+shist+'</div><p class="fc-note">About '+esc(fmt(usualShop))+' over '+d+' days, going by your past months.</p>',{cls:''})+
      ui.pnl('fp-ess','Monthly essentials','still to spend until payday · edit any',ess+
        '<div class="fp-foot"><button type="button" class="btn sm" data-add="ess">+ Add expense</button><span class="fp-tot">Total <b id="fp-ess-t"></b></span></div>',{cls:''})+
      ui.pnl('fp-adv','Advance payments','paid from Pay myself, back next payday',prev+adv,{cls:''})+
      '</div></div>'+
      '<div class="fp-reset"><button type="button" class="btn ghost sm" id="fp-reset">Reset to defaults</button></div>'+
      '<details class="notes"><summary>How this is worked out</summary>'+
        '<p>Remaining comes from column G of '+esc(R.cur.name)+', with your Pay myself already set aside. Payday is taken as the 20th, the latest you usually get paid, so this covers '+d+' days, today to '+esc(until)+'.</p>'+
        '<p>Bills you tick, your monthly essentials and InDrive are taken off. Paid bills are already out of Remaining, so they start unticked. Essentials and InDrive start at your average per day over your last '+R.hist.length+' full months, times the days left.</p>'+
        '<p>Predict food: your shopping cap is taken off too, and what is left is for food. Predict shopping: your food cap is taken off, and what is left is for shopping.</p>'+
        '<p>An advance to Touheed or Mama is paid out of Pay myself: lower Pay myself in the sheet when you pay it. It does not touch this budget, and at the next payday you owe that much less, which the savings outlook counts as saved. If you also logged the advance as an entry, Remaining went down by it, so it is added back here.</p>'+
        '<p>What you enter here is kept in this browser.</p></details>'+
      labView()+outlookView()+planView()+
    '</div>';
  }

  function draw(ui){
    UIref=ui||UIref;
    var root=$('#fp');if(!root||!R||R.msg) return;
    var s=load(),id=R.id;
    function bucket(){return s.bills[id]=s.bills[id]||{};}
    function adv(k){var a=s.adv[id]=s.adv[id]||{};return a[k]=a[k]||{};}
    function storeBill(b){
      var o=bucket();
      if(b.extra){var j=+b.key.slice(1);o._extra=o._extra||[];o._extra[j]={label:b.label,amt:b.amt};}
      else o[b.key]={amt:b.amt,on:b.on};
    }
    function storeEss(e){
      if(e.extra){var j=+e.key.slice(1);s.essExtra=s.essExtra||[];s.essExtra[j]={label:e.label,amt:e.amt};}
      else s.ess[e.key]=e.amt;
    }
    root.addEventListener('input',function(e){
      var t=e.target,o=t.closest('[data-out]'),pl=t.closest('[data-plan]'),lb=t.closest('[data-lab]');
      if(t.hasAttribute('data-fcmp')){s.fcmp=t.value;save();update();return;}
      if(lb||t.dataset.labm){s.lab=labIn();if(lb) s.lab[lb.dataset.lab]=+t.value;else s.lab[t.dataset.labm]=t.dataset.labm==='salFrom'?+t.value:t.value;save();drawLab();return;}
      if(o){
        var ov=amt(t.value);
        if(o.dataset.out==='base') s.base=ov;
        else if(o.dataset.out==='next') s.next=ov==null?null:{id:id,amt:ov};
        else if(o.dataset.out==='shop') s.shopLimit=ov;
        else if(o.dataset.out==='lumplim') s.lumpLimit=ov;
        else if(o.dataset.out==='groom') s.groomAlt=t.checked;
        else if(o.dataset.out==='goal') s.goal=ov;
        else if(o.dataset.out==='target') s.target=ov;
        else if(o.dataset.out==='essf-laundry'||o.dataset.out==='essf-groom'){s.essF=s.essF||{};s.essF[o.dataset.out.slice(5)]=ov;}
        else if(o.dataset.out==='cutride'){s.cutRide=t.checked;var so=$('.sp-order',root);if(so) so.textContent='Shopping is cut most, then surprise buys, then food'+(t.checked?' and InDrive':'')+'.';}
        else if(o.dataset.out==='goalm') s.goalYm=t.value;
        else s.lumps=t.checked;
        save();update();return;
      }
      if(pl){
        var P=s[pl.dataset.kind||'planned'][+pl.dataset.plan];
        if(t.classList.contains('ol-m')) P.ym=t.value;else if(t.classList.contains('fp-lbl')) P.label=t.value;else P.amt=amt(t.value)||0;
        $$('[data-plan="'+pl.dataset.plan+'"][data-kind="'+(pl.dataset.kind||'planned')+'"]',root).forEach(function(r){
          if(r===pl) return;
          var sel=$('select',r),lbl=$('.fp-lbl',r),mi=$('.fp-in input',r);
          if(sel) sel.value=P.ym;if(lbl) lbl.value=P.label||'';if(mi) mi.value=P.amt?P.amt.toLocaleString('en-US'):'';
        });
        save();update();return;
      }
      var row=t.closest('[data-bill],[data-ess],[data-cap],[data-adv]');
      if(!row) return;
      var v=amt(t.value),isLbl=t.classList.contains('fp-lbl');
      if(row.dataset.bill!=null){
        var b=R.bills.find(function(x){return x.key===row.dataset.bill;});
        if(isLbl) b.label=t.value;else if(t.type!=='checkbox') b.amt=v||0;
        storeBill(b);
      }else if(row.dataset.ess!=null){
        var x=R.ess.find(function(y){return y.key===row.dataset.ess;});
        if(isLbl) x.label=t.value;else x.amt=v||0;
        storeEss(x);
      }else if(row.dataset.cap){
        var other;
        s[row.dataset.cap+'Cap']=v;
      }
      else{
        var a=adv(row.dataset.adv);
        if(t.type==='checkbox') a.logged=t.checked;
        else if(t.closest('.fp-fee')) s.fees[row.dataset.adv]=v||0;
        else a.amt=v||0;
      }
      save();update();
    });
    root.addEventListener('change',function(e){
      var t=e.target;
      if(t.type==='checkbox'&&t.closest('[data-bill]')){
        var b=R.bills.find(function(x){return x.key===t.closest('[data-bill]').dataset.bill;});
        b.on=t.checked;t.closest('.fp-row').classList.toggle('off',!b.on);storeBill(b);save();update();
      }
      // tidy the number once you leave the box
      if(t.matches('.fp-in input')){var v=amt(t.value);t.value=v==null?'':v.toLocaleString('en-US');}
    });
    root.addEventListener('click',function(e){
      var t=e.target.closest('button');if(!t) return;
      if(t.dataset.pmode){if(s.mode!==t.dataset.pmode){s.mode=t.dataset.pmode;save();rerender();}}
      else if(t.dataset.use){
        var box=t.closest('[data-cap]'),inp=$('.fp-total input',box),u=+t.dataset.use;
        inp.value=u.toLocaleString('en-US');
        s[box.dataset.cap+'Cap']=u;save();update();
      }
      else if(t.dataset.frange){s.frange=t.dataset.frange;save();$$('[data-frange]',root).forEach(function(x){x.setAttribute('aria-pressed',String(x===t));});var fc=$('.fd-cmp',root);if(fc) fc.hidden=s.frange==='60';update();}
      else if(t.dataset.level){s.level=t.dataset.level;save();$$('[data-level]',root).forEach(function(x){x.setAttribute('aria-pressed',String(x===t));});update();}
      else if(t.dataset.olfs!=null){setOlFS(t.dataset.olfs==='1');}
      else if(t.hasAttribute('data-onlyfood')){s.onlyFood=!(s.onlyFood===true);save();update();}
      else if(t.hasAttribute('data-labreset')){s.lab=Object.assign({},LAB0);save();$$('[data-lab] input',root).forEach(function(x){x.value=s.lab[x.closest('[data-lab]').dataset.lab];});$$('[data-labm]',root).forEach(function(x){x.value=x.dataset.labm==='salFrom'?'0':'';});drawLab();}
      else if(t.dataset.hz){s.hz=+t.dataset.hz;save();$$('[data-hz]',root).forEach(function(x){x.setAttribute('aria-pressed',String(x===t));});update();}
      else if(t.dataset.add==='plan'){var M=months(1);s.planned=(s.planned||[]).concat([{ym:M[0].ym,label:'',amt:0}]);save();var inLab=!!t.closest('#fp-lab');rerender(function(){focusLast((inLab?'#fp-lab ':'#fp-out ')+'.ol-plan:not(.ol-inflow) .fp-lbl');});}
      else if(t.dataset.setTarget){s.target=+t.dataset.setTarget;save();var ti=$('[data-out="target"] input',root);if(ti) ti.value=s.target.toLocaleString('en-US');update();}
      else if(t.dataset.add==='inflow'){var M2=months(1);s.inflows=(s.inflows||[]).concat([{ym:M2[0].ym,label:'',amt:0}]);save();var inLab2=!!t.closest('#fp-lab');rerender(function(){focusLast((inLab2?'#fp-lab ':'#fp-out ')+'.ol-inflow .fp-lbl');});}
      else if(t.classList.contains('fp-del')&&t.closest('[data-plan]')){var dp=t.closest('[data-plan]');s[dp.dataset.kind||'planned'].splice(+dp.dataset.plan,1);save();rerender();}
      else if(t.dataset.add==='bill'){var o=bucket();o._extra=(o._extra||[]).concat([{label:'',amt:0}]);save();rerender(function(){focusLast('[data-bill] .fp-lbl');});}
      else if(t.dataset.add==='ess'){s.essExtra=(s.essExtra||[]).concat([{label:'',amt:0}]);save();rerender(function(){focusLast('[data-ess] .fp-lbl');});}
      else if(t.classList.contains('fp-del')){
        var r=t.closest('[data-bill],[data-ess]'),k=r.dataset.bill!=null?r.dataset.bill:r.dataset.ess,j=+k.slice(1);
        if(r.dataset.bill!=null) bucket()._extra.splice(j,1);else s.essExtra.splice(j,1);
        save();rerender();
      }
      else if(t.id==='fp-reset'){
        if(!confirm('Reset bills, essentials, caps and the InDrive choice to the defaults? Advances stay.')) return;
        delete s.bills[id];s.ess={};delete s.essExtra;delete s.shopCap;delete s.foodCap;save();rerender();
      }
    });
    root.addEventListener('keydown',function(e){
      if(e.key==='Escape'&&olFS) setOlFS(false);
    });
    update();
  }
  function focusLast(sel){var l=$$(sel.charAt(0)==='#'?sel:'#fp '+sel);if(l.length) l[l.length-1].focus({preventScroll:true});}
  function rerender(then){
    var y=window.scrollY;if(window.LedgerUI) LedgerUI.rerender();window.scrollTo(0,y);if(then) then();
  }

  function update(){
    var I=inputs(R),C=compute(R,I),d=R.days,food=I.mode==='food',Cfull=C;
    if(food&&I.onlyFood) C=compute(R,I,true);
    $$('[data-onlyfood]').forEach(function(b){b.setAttribute('aria-pressed',String(!!C.only));b.hidden=!food;});
    var what=food?'food':'shopping',capWhat=food?'shopping':'food';
    var lv,word,k,big,lead,usual=food?R.usual.food:R.usual.shop;
    if(C.left==null){
      lv='none';word='Set your '+capWhat+' cap';k='';big=null;
      lead='Enter how much you will allow yourself for '+capWhat+' until '+fmtDay(R.lastDay)+', and this works out what is left for '+what+'.';
    }else{
      var pd=food?C.dayLimit:C.left/d,norm='You usually spend about '+fmt(r100(usual*d))+' on '+what+' in that time.';
      lv=C.left<=0?'critical':pd>=usual?'good':pd>=usual*0.6?'warning':'critical';
      word=C.left<=0?'Pay myself will be touched':lv==='good'?'Pay myself stays untouched':lv==='warning'?'Tight, but doable':'Too little left for '+what;
      k=C.left<=0?'Short by':'You can spend on '+what+' until '+fmtDay(R.lastDay);
      big=Math.abs(C.left);
      lead=C.left<=0
        ?'Your bills, essentials, InDrive and '+capWhat+' cap already come to '+fmt(-C.left)+' more than you have. That, and any '+what+', would come out of Pay myself, so lower Pay myself from '+fmt(C.kept)+' to '+fmt(C.rec)+' (recommended), or lower a cap or an estimate to make room.'
        :lv==='good'?'Keep '+what+' under '+fmt(C.left)+' and stick to your '+capWhat+' cap, and Pay myself stays untouched. '+norm
        :'That is less than usual. '+norm+' Stay under it, or lower your '+capWhat+' cap, to keep Pay myself untouched'+(C.rec!==C.kept?'. If you eat as usual, lower Pay myself to '+fmt(C.rec)+' (recommended).':'.');
    }
    // only food: no essentials, InDrive or shopping cap in the sums, so none in the words either
    if(C.only&&lead) lead=lead.replace('Your bills, essentials, InDrive and shopping cap already come to','The bills still to pay already come to').replace(' and stick to your shopping cap,',',').replace(', or lower your shopping cap,',',').replace(' Lower a cap or an estimate to make room.','');
    $('#fp-hero').className='pnl m-hero fp-hero m-'+lv;
    $('#fp-icon').textContent={good:'✓',warning:'!',critical:'✕',none:'?'}[lv];
    $('#fp-word').textContent=word;$('#fp-ans-k').textContent=k;
    var a=$('#fp-ans');a.textContent=big==null?'':fmt(big);a.classList.toggle('neg',C.left!=null&&C.left<=0);
    $('#fp-lead').textContent=lead;
    var row=function(t,v,cls){return '<div'+(cls?' class="'+cls+'"':'')+'><dt>'+esc(t)+'</dt><dd>'+v+'</dd></div>';},neg=function(v){return '−'+esc(fmt(v));};
    $('#fp-sum').innerHTML=
      row('Remaining (column G)',esc(fmtS(R.remaining)))+
      row('Left for '+what,C.left==null?'–':esc(fmtS(C.left)),'tot fp-lead-row'+(C.left!=null&&C.left<0?' neg':''))+
      (C.advIn?row('Advances already logged, paid from Pay myself','+'+esc(fmt(C.advIn))):'')+
      row('Bills still to pay',neg(C.bills))+
      (C.only?row('Monthly essentials, InDrive and shopping cap','<span class="fp-miss">left out (only food)</span>'):
      row('Monthly essentials',neg(C.ess))+
      row('InDrive (predicted, '+R.ride.days+' days)',neg(C.ride))+
      (food||C.cap==null?row('Your '+capWhat+' cap',C.cap==null?'<span class="fp-miss">not set</span>':neg(C.cap))
        :row('Your food cap'+(C.foodToday?', less '+fmt(C.foodToday)+' already spent today':''),neg(C.need))))+
      row('Pay myself (as in the sheet)'+(C.adv?'; the '+fmt(C.adv)+' advance comes back next payday':''),esc(fmt(C.kept)))+
      (C.rec!==C.kept?row('Recommended Pay myself, to cover a '+fmt(C.short)+' shortfall'+(C.foodNeed>0?' (with your usual '+fmt(C.foodNeed)+' of food to payday)':''),esc(fmt(C.rec)),'tot fp-rec'):'');
    $('#fp-bills-t').textContent=fmt(C.bills);
    $('#fp-ess-t').textContent=fmt(Cfull.ess);
    // the predicted side
    var pv=$('#fp-pred');
    pv.textContent=C.left==null?'Set your '+capWhat+' cap first':fmtS(C.left);
    pv.classList.toggle('neg',C.left!=null&&C.left<=0);pv.classList.toggle('miss',C.left==null);
    $('#fp-pred-d').textContent=C.left!=null&&C.left>0?'until '+fmtDay(R.lastDay):'';
    var cd=$('[data-capd]');
    if(cd) cd.textContent=C.cap==null?'':cd.dataset.capd==='food'
      ?'From today to '+fmtDay(R.lastDay)+(C.foodToday?', counting the '+fmt(C.foodToday)+' already spent on food today':'')+'.'
      :'From today to '+fmtDay(R.lastDay)+'.';
    drawDaily();
    // the line on the food chart: your food cap, or the food budget it predicts
    var line=$('#fp-capline'),mx=+$('#fp-fchart').dataset.max,fv=food?C.left:C.cap;
    line.hidden=!(fv>0);
    if(fv>0){line.style.bottom=Math.min(100,fv/mx*100).toFixed(1)+'%';$('span',line).textContent=(food?'Budget ':'Cap ')+K(fv);}
    $('#fp-capleg').textContent=food?'Predicted food budget':'Your food cap';
    PEOPLE.forEach(function(p){
      var ad=I.adv[p.key]||{},fee=I.fees[p.key]!=null?I.fees[p.key]:p.fee,n=$('[data-next="'+p.key+'"]');
      n.textContent=ad.amt?'Next payday you pay '+fmt(Math.max(0,fee-ad.amt))+' instead of '+fmt(fee)+', and '+fmt(Math.min(ad.amt,fee))+' goes back to Pay myself.':'No advance this month.';
    });
    drawOutlook(I,Cfull);
  }


  // ---------------------------------------------------------------- food per day
  // which past cycle the ghost bars come from: the one you picked, else the cycle before this one
  function fcmpCycle(){
    var cs=R.food.cycles||[],k=load().fcmp;
    if(k==='none'||!cs.length) return null;
    return cs.filter(function(c){return c.key===k;})[0]||cs[0];
  }
  function fcmpPick(){
    var cs=R.food.cycles||[];if(!cs.length) return '';
    var c=fcmpCycle(),k=c?c.key:'none';
    return '<label class="fd-cmp"'+(load().frange==='60'?' hidden':'')+'><span>Compare with</span><select class="inline lab-m" data-fcmp aria-label="Compare with">'+
      '<option value="none"'+(k==='none'?' selected':'')+'>Nothing</option>'+
      cs.map(function(x,j){return '<option value="'+x.key+'"'+(x.key===k?' selected':'')+'>'+esc(x.name)+(j===0?' (last cycle)':'')+'</option>';}).join('')+'</select></label>';
  }
  /* Where charts of many bars turn into rows; styles.css has the same width. */
  function phone(){return window.matchMedia('(max-width:640px)').matches;}
  function drawDaily(){
    var box=$('#fd-chart');if(!box) return;
    var F=R.food,cyc=load().frange!=='60',now=F.now;
    var a=cyc?R.cur.start:now-59,b=cyc?R.lastDay:now,n=b-a+1;
    var W=Math.max(280,box.clientWidth),H=W<520?180:200,pl=40,pr=10,pt=16,pb=24,iw=W-pl-pr,ih=H-pt-pb;
    var usual=R.usual.food,mx=usual,G=cyc?fcmpCycle():null,ghost=function(i){if(!G) return null;var gd=G.start+i;return gd<=G.end?(F.byDay[gd]||0):null;};
    for(var d=a;d<=Math.min(b,now);d++) mx=Math.max(mx,F.byDay[d]||0);
    if(G) for(var gi=0;gi<n;gi++) mx=Math.max(mx,ghost(gi)||0);
    var tipOf=function(i){
      var day=a+i,v=F.byDay[day]||0,gv=ghost(i);
      return fmtDay(day)+(day===now?' (today)':'')+'\n'+(day>now?'Still to come':v?'Food '+fmt(v)+'\n'+(F.items[day]||[]).slice(0,4).join('\n'):F.logged[day]?'No food logged':'Nothing logged this day')+
        (gv!=null?'\n'+G.name+', day '+(i+1)+' ('+fmtDay(G.start+i)+'): '+(gv?fmt(gv):'no food logged'):'');
    };
    // round gridlines: a nice step, four or so of them
    var stp=Viz.niceMax(mx*1.1/4),nt=Math.ceil(mx*1.1/stp),top=stp*nt,Y=function(v){return pt+ih*(1-v/top);},bw=iw/n,gap=Math.min(2,bw*0.25);
    var g='';
    for(var t=0;t<=nt;t++){var v=stp*t;g+='<line class="ol-grid'+(t===0?' zero':'')+'" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+Y(v).toFixed(1)+'" y2="'+Y(v).toFixed(1)+'"/><text class="ol-ax" x="'+(pl-6)+'" y="'+(Y(v)+3.5).toFixed(1)+'" text-anchor="end">'+esc(K(v))+'</text>';}
    var bars='',ghosts='',spent=0,days=0,lab='',every=Math.max(1,Math.ceil(n*46/iw));
    for(var i=0;i<n;i++){
      var day=a+i,x=pl+i*bw,v2=F.byDay[day]||0,past=day<=now;
      // days with nothing logged at all are gaps in the record, not days without food
      if(past&&(F.logged[day]||v2)){days++;spent+=v2;}
      var gv=ghost(i);
      var tip=tipOf(i);
      if(gv) ghosts+='<rect class="fd-ghost" x="'+(x+gap/2).toFixed(1)+'" y="'+Y(gv).toFixed(1)+'" width="'+Math.max(1,bw-gap).toFixed(1)+'" height="'+(pt+ih-Y(gv)).toFixed(1)+'" rx="'+Math.min(3,bw/4).toFixed(1)+'"/>';
      if(past&&v2>0) bars+='<rect class="fd-bar'+(day===now?' now':'')+'" x="'+(x+gap/2).toFixed(1)+'" y="'+Y(v2).toFixed(1)+'" width="'+Math.max(1,bw-gap).toFixed(1)+'" height="'+(pt+ih-Y(v2)).toFixed(1)+'" rx="'+Math.min(3,bw/4).toFixed(1)+'"/>';
      else if(!past) bars+='<rect class="fd-future" x="'+(x+gap/2).toFixed(1)+'" y="'+(pt+ih-2)+'" width="'+Math.max(1,bw-gap).toFixed(1)+'" height="2"/>';
      bars+='<rect class="fd-hit" data-tip="'+esc(tip)+'" x="'+x.toFixed(1)+'" y="'+pt+'" width="'+bw.toFixed(1)+'" height="'+ih+'"/>';
      if(day===now||(i%every===0&&Math.abs(day-now)>=every)) lab+='<text class="ol-ax'+(day===now?' ol-cur':'')+'" x="'+(x+bw/2).toFixed(1)+'" y="'+(H-6)+'" text-anchor="middle">'+esc(day===now?'Today':fmtDay(day))+'</text>';
    }
    var lines='<line class="fd-use" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+Y(usual).toFixed(1)+'" y2="'+Y(usual).toFixed(1)+'"/>';
    if(phone()){
      // a month of thin bars is hard to read and to tap on a phone: a small calendar instead, stronger where more was spent
      var cells=['Mon','Tue','Wed','Thu','Fri','Sat','Sun'].map(function(w){return '<span class="fd-wd">'+w+'</span>';}).join(''),lead=(new Date(a*DAY).getUTCDay()+6)%7,most=1;
      for(var q=0;q<n;q++) most=Math.max(most,F.byDay[a+q]||0);
      for(q=0;q<lead;q++) cells+='<span></span>';
      for(q=0;q<n;q++){
        var dq=a+q,vq=dq<=now?F.byDay[dq]||0:0,dn=new Date(dq*DAY).getUTCDate();
        cells+='<span class="fd-c'+(dq===now?' now':dq>now?' next':'')+'" tabindex="0" data-tip="'+esc(tipOf(q))+'" style="--a:'+(vq>0?(0.16+0.6*vq/most).toFixed(2):0)+'"><small>'+esc(q===0||dn===1?fmtDay(dq):dn)+'</small><b>'+(vq>0?esc(K(vq)):'')+'</b></span>';
      }
      box.innerHTML='<div class="fd-cal" role="group" aria-label="Food spent each day">'+cells+'</div>';
    }else
    box.innerHTML='<svg width="'+W+'" height="'+H+'" viewBox="0 0 '+W+' '+H+'" role="img" aria-label="Food spent each day">'+g+bars+ghosts+lines+lab+'</svg>';
    var st=(cyc?'This cycle: ':'Last 60 days: ')+fmt(spent)+' on food, '+fmt(spent/Math.max(1,days))+' a day over the '+days+(days===1?' day':' days')+' you logged'+(phone()?' · usually '+fmt(usual):'');
    // the comparison cycle up to the same day of its cycle
    if(G){var upto=Math.min(n,now-a+1),gs=0;for(var gk=0;gk<upto;gk++) gs+=ghost(gk)||0;
      st+=' · '+G.name+' by day '+upto+': '+fmt(gs)+(gs>0?' ('+(spent>=gs?'+':'\u2212')+fmt(Math.abs(spent-gs))+' now)':'');}
    $('#fd-stats').textContent=st;
  }

  // ---------------------------------------------------------------- money in, out and saved (shown on Insights)
  /* One column per month since January: what you were paid (Income tab), split into
     what went to Pay myself and what was spent (Tracking tab), with what was left over,
     or what came from earlier money when spending and saving came to more than the pay.
     Saved is how much Pay myself grew that cycle; Pay myself is a running total, so the
     first recorded month counts in full. Months the Tracking tab does not cover use the
     Saved column of the Income tab. */
  var FULLMON=['January','February','March','April','May','June','July','August','September','October','November','December'];
  function ymKey(day){var d=new Date(day*DAY);return d.getUTCFullYear()+'-'+('0'+(d.getUTCMonth()+1)).slice(-2);}
  function ymName(k,full){var y=+k.slice(0,4),m=+k.slice(5)-1;return full?FULLMON[m]+' '+y:MON[m];}
  function cashflow(M){
    var inc=L.S.income||{},cyc=Logic.cyclePeriods(M.parsed,M.today),byYm={};
    cyc.forEach(function(c){byYm[ymKey(c.start)]=c;});
    var keys=Object.keys(inc).concat(Object.keys(byYm)).filter(function(k){return k>='2026-01';}).sort();
    if(!keys.length) return [];
    var out=[],y=+keys[0].slice(0,4),m=+keys[0].slice(5),end=keys[keys.length-1],prevPM=null,runPM=null,prevC=null;
    for(;;){
      var k=y+'-'+('0'+m).slice(-2);
      if(k>end) break;
      var c=byYm[k],i=inc[k]||{},row={key:k,received:i.received!=null?i.received:null,note:i.note||''};
      // left over from last month: the previous cycle's Remaining in column G (unknown when it has none)
      var pr=out.length?out[out.length-1]:null;
      row.carry=prevC&&prevC.bal&&prevC.bal.remaining!=null?prevC.bal.remaining:null;
      row.carrySrc=row.carry!=null?'remaining':null;
      row.prevName=pr?ymName(pr.key,true):'';
      prevC=c||null;
      if(c){
        var A=Logic.aggregate(c),pm=c.tx.filter(function(t){return t.cat==='savings';}).reduce(function(a,t){return a+t.amt;},0);
        row.kind=c.open?'open':'tracked';row.spent=A.spent;row.by=A.by;row.other=A.other;
        row.saved=i.saved!=null?i.saved:pm>0?(prevPM!=null?pm-prevPM:pm):0;
        row.first=pm>0&&prevPM==null&&i.saved==null;row.pm=pm>0?pm:null;
        prevPM=pm>0?pm:prevPM;runPM=null;
      }else{
        row.saved=i.saved!=null?i.saved:null;
        row.kind=row.saved!=null&&row.received!=null?'partial':'untracked';
        // no spending record: whatever was not saved is taken as spent
        row.spent=row.kind==='partial'?Math.max(0,row.received-row.saved):null;
        // months before the Tracking tab: Pay myself builds up from the Saved column
        runPM=row.saved!=null?(runPM||0)+row.saved:null;row.pm=runPM;row.pmEst=runPM!=null;
        prevPM=null;
      }
      row.left=row.received!=null&&row.spent!=null&&row.saved!=null?row.received-row.spent-row.saved:null;
      out.push(row);
      if(++m>12){m=1;y++;}
    }
    return out;
  }

  var CF=null;
  // late in a cycle, offer to start the next one from here
  function cycAsk(M){
    if(M.today-R.cur.start<24) return '';
    var i=FULLMON.map(function(m){return m.toLowerCase();}).indexOf(String(R.cur.name).toLowerCase()),next=i<0?'the next':FULLMON[(i+1)%12];
    return '<section class="pnl cf-ask"><div class="pnl-b"><div class="cf-ask-t"><b>Got paid? Start '+esc(next)+'’s pay cycle</b><span>Adds the new month to the sheet with your Pay myself and balances, records the salary, and closes '+esc(R.cur.name)+'’s totals.</span></div>'+
      '<button type="button" class="btn primary sm" data-open-cycle>Start '+esc(next)+'</button></div></section>';
  }
  function cfPrompt(){
    var k=ymKey(R.cur.start),i=(L.S.income||{})[k];
    if(i&&i.received!=null) return '';
    return '<section class="pnl cf-ask" id="cf-ask"><div class="pnl-b"><div class="cf-ask-t"><b>New pay cycle · '+esc(ymName(k,true))+'</b><span>How much did you receive this payday? It keeps the money in, out and saved chart on Insights up to date.</span></div>'+
      '<div class="cf-ask-f" data-cf-month="'+k+'"><span class="fp-in"><span>Rs</span><input class="inline" inputmode="numeric" enterkeyhint="done" autocomplete="off" placeholder="Salary received" aria-label="Salary received"></span>'+
      '<button type="button" class="btn primary sm" data-cf-save>Save</button></div></div></section>';
  }
  function cfView(M,ui){
    ui0=ui;CF=cashflow(M);
    if(!CF.length) return '';
    return ui0.pnl('cf','Money in, out and saved','each pay cycle since '+esc(ymName(CF[0].key,true)),
      '<div class="cf-kpis" id="cf-kpis"></div>'+
      '<div class="cf-chart" id="cf-chart"></div>'+
      '<div class="legend sm"><span><i class="sw cf-sav"></i>Saved to Pay myself</span><span><i class="sw cf-sp"></i>Spent</span><span><i class="sw cf-lo"></i>Left over</span><span><i class="sw cf-ex"></i>From earlier money</span><span class="wide"><i class="sw cf-rc"></i>Pay received</span><span class="wide"><i class="sw cf-pmsw"></i>Pay myself balance</span><span class="wide"><i class="sw cf-nt"></i>Not tracked</span></div>'+
      '<div class="cf-detail" id="cf-detail"></div>',{cls:'cf-pnl'});
  }
  var ui0=null;
  function cfSel(){var s=load().cfSel;return CF.some(function(r){return r.key===s;})?s:CF[CF.length-1].key;}
  /* The same months on a phone: a line each, newest first, with the three figures over one bar. */
  function cfRows(sel){
    var mx=1,all=load().cfAll===true,L0=CF.slice().reverse(),est=false,w=function(v){return (v/mx*100).toFixed(2)+'%';};
    CF.forEach(function(r){mx=Math.max(mx,r.received||0,(r.spent||0)+Math.max(0,r.saved||0));});
    var html=(all?L0:L0.slice(0,6)).map(function(r){
      var bar='',seg=function(c,v){if(v>0) bar+='<i class="'+c+'" style="width:'+w(v)+'"></i>';},known=r.kind!=='untracked',sv=Math.max(0,r.saved||0),sp=r.spent||0;
      if(known){
        var within=Math.max(0,Math.min(sp,(r.received!=null?r.received:sv+sp)-sv));
        seg('cf-sav',sv);seg('cf-sp'+(r.kind==='partial'?' est':''),within);seg('cf-ex',sp-within);seg('cf-lo',r.left||0);
        if(r.kind==='partial') est=true;
      }else seg('cf-nt',r.received||0);
      return '<button type="button" class="cf-row'+(r.key===sel?' on':'')+'" data-cf="'+r.key+'" aria-pressed="'+(r.key===sel)+'"><span class="cf-rm">'+esc(ymName(r.key))+(r.kind==='open'?' <small>so far</small>':'')+'</span>'+
        '<span>'+(r.received!=null?esc(K(r.received)):'\u2013')+'</span>'+(known?'<span>'+(r.kind==='partial'?'~':'')+esc(K(sp))+'</span><span>'+((r.saved||0)<0?'\u2212':'')+esc(K(Math.abs(r.saved||0)))+'</span>':'<span class="cf-rn">not tracked</span>')+
        '<span class="cf-bar">'+bar+'</span></button>';
    }).join('');
    return '<div class="cf-rows"><div class="cf-rh" aria-hidden="true"><span></span><span>In</span><span>Out</span><span>Saved</span></div>'+html+'</div>'+
      (CF.length>6?'<button type="button" class="lnk cf-more" data-cf-all>'+(all?'Show the last 6 months':'Show all '+CF.length+' months')+'</button>':'')+
      (est?'<p class="mini">~ is an estimate: the pay less what was saved.</p>':'');
  }
  function drawCf(){
    var box=$('#cf-chart');if(!box||!CF||!CF.length) return;
    var sel=cfSel(),n=CF.length;
    // the year so far
    // Pay myself carries over month to month, so the latest figure is everything saved
    var rec=0,spent=0,pm=null,pmAt=null;
    CF.forEach(function(r){if(r.received!=null) rec+=r.received;if(r.kind==='tracked'||r.kind==='open') spent+=r.spent;if(r.pm!=null){pm=r.pm;pmAt=r.key;}});
    var tile=function(k,v,sub,cls){return '<div><span>'+esc(k)+'</span><b class="'+(cls||'')+'">'+v+'</b><small>'+sub+'</small></div>';};
    $('#cf-kpis').innerHTML=
      tile('Received',esc(fmt(rec)),CF.filter(function(r){return r.received!=null;}).length+' paydays')+
      tile('Spent',esc(fmt(spent)),'in the months you tracked')+
      tile('Saved',pm!=null?esc(fmt(pm)):'\u2013',pm!=null?'Pay myself now, as of '+esc(ymName(pmAt,true)):'no Pay myself row yet')+
      tile('Kept',pm!=null&&rec?Math.round(pm/rec*100)+'<small>%</small>':'\u2013','of everything you were paid');
    if(phone()){box.innerHTML=cfRows(sel);drawCfDetail(sel);return;}
    var W=Math.max(300,box.clientWidth),H=W<520?240:300,pl=46,pr=8,pt=26,pb=40,iw=W-pl-pr,ih=H-pt-pb;
    var mx=1;CF.forEach(function(r){mx=Math.max(mx,r.received||0,(r.spent||0)+Math.max(0,r.saved||0),r.pm||0);});
    var stp=Viz.niceMax(mx*1.08/4),nt=Math.ceil(mx*1.08/stp),top=stp*nt,Y=function(v){return pt+ih*(1-v/top);},hY=function(v){return ih*v/top;};
    var slot=iw/n,bw=Math.min(54,slot*0.62),g='';
    for(var t=0;t<=nt;t++){var v=stp*t;g+='<line class="ol-grid'+(t===0?' zero':'')+'" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+Y(v).toFixed(1)+'" y2="'+Y(v).toFixed(1)+'"/><text class="ol-ax" x="'+(pl-6)+'" y="'+(Y(v)+3.5).toFixed(1)+'" text-anchor="end">'+esc(K(v))+'</text>';}
    var cols='',vals='';
    CF.forEach(function(r,i){
      var cx=pl+slot*i+slot/2,x=cx-bw/2,base=pt+ih,parts='',tip=ymName(r.key,true)+(r.kind==='open'?' (so far)':'');
      if(r.key===sel) cols+='<rect class="cf-selbg" x="'+(pl+slot*i+1).toFixed(1)+'" y="'+(pt-20)+'" width="'+(slot-2).toFixed(1)+'" height="'+(ih+20)+'" rx="3"/>';
      if(r.kind==='untracked'){
        if(r.received!=null) parts+='<rect class="cf-nt" x="'+x.toFixed(1)+'" y="'+Y(r.received).toFixed(1)+'" width="'+bw.toFixed(1)+'" height="'+hY(r.received).toFixed(1)+'" rx="3"/><text class="cf-q" x="'+cx.toFixed(1)+'" y="'+(Y(r.received/2)+4).toFixed(1)+'" text-anchor="middle">?</text>';
        tip+='\nReceived '+(r.received!=null?fmt(r.received):'not entered')+'\nSpending and saving not tracked';
      }else{
        var y=base,sv=Math.max(0,r.saved||0),sp=r.spent||0,cap=r.received!=null?r.received:sv+sp;
        var seg=function(cls,v){if(!(v>0)) return;var h=hY(v);parts+='<rect class="'+cls+'" x="'+x.toFixed(1)+'" y="'+(y-h).toFixed(1)+'" width="'+bw.toFixed(1)+'" height="'+Math.max(0,h-1).toFixed(1)+'"/>';y-=h;};
        seg('cf-sav',sv);
        // spending up to the pay, and any beyond it, which came from earlier money
        var within=Math.max(0,Math.min(sp,cap-sv));
        seg('cf-sp'+(r.kind==='partial'?' est':''),within);
        seg('cf-ex',sp-within);
        if(r.left>0) seg('cf-lo',r.left);
        tip+='\nReceived '+(r.received!=null?fmt(r.received):'not entered')+'\nSaved '+fmtS(r.saved)+(r.first?' (first record of Pay myself)':'')+'\nSpent '+fmt(sp)+(r.kind==='partial'?' (estimate: pay minus saved)':'')+
          (r.left!=null?'\n'+(r.left>=0?'Left over '+fmt(r.left):'From earlier money '+fmt(-r.left)):'')+(r.received?'\nSavings rate '+Math.round((r.saved||0)/r.received*100)+'%':'');
      }
      if(r.received!=null) parts+='<line class="cf-rc" x1="'+(x-3).toFixed(1)+'" x2="'+(x+bw+3).toFixed(1)+'" y1="'+Y(r.received).toFixed(1)+'" y2="'+Y(r.received).toFixed(1)+'"/>';
      // pay labels go on top of everything, the balance line included
      if(r.received!=null) vals+='<text class="cf-v" x="'+cx.toFixed(1)+'" y="'+(Y(Math.max(r.received,(r.spent||0)+Math.max(0,r.saved||0)))-6).toFixed(1)+'" text-anchor="middle">'+esc(K(r.received))+'</text>';
      var rate=r.pm!=null?K(r.pm):'–';
      if(r.pm!=null) tip+='\nPay myself balance '+fmt(r.pm)+(r.pmEst?' (from the Income tab)':'');
      cols+='<g class="cf-col'+(r.key===sel?' on':'')+'" data-cf="'+r.key+'" data-tip="'+esc(tip)+'">'+parts+
        '<text class="ol-ax cf-m'+(r.key===sel?' ol-cur':'')+'" x="'+cx.toFixed(1)+'" y="'+(H-22)+'" text-anchor="middle">'+esc(ymName(r.key))+'</text>'+
        '<text class="cf-r" x="'+cx.toFixed(1)+'" y="'+(H-8)+'" text-anchor="middle">'+rate+'</text>'+
        '<rect class="cf-hit" x="'+(pl+slot*i).toFixed(1)+'" y="0" width="'+slot.toFixed(1)+'" height="'+H+'"/></g>';
    });
    // Pay myself balance: a line through the months it is known, broken where it is not
    var pmLine='',seg=[],flush=function(){if(seg.length>1) pmLine+='<path class="cf-pm" d="M'+seg.join('L')+'"/>';seg=[];};
    CF.forEach(function(r,i){
      var cx=pl+slot*i+slot/2;
      if(r.pm==null){flush();return;}
      seg.push(cx.toFixed(1)+','+Y(r.pm).toFixed(1));
    });
    flush();
    CF.forEach(function(r,i){if(r.pm!=null) pmLine+='<circle class="cf-pmd'+(r.pmEst?' est':'')+'" cx="'+(pl+slot*i+slot/2).toFixed(1)+'" cy="'+Y(r.pm).toFixed(1)+'" r="4.5"/>';});
    box.innerHTML='<svg width="'+W+'" height="'+H+'" viewBox="0 0 '+W+' '+H+'" role="img" aria-label="Pay received each month, split into saved, spent and left over">'+
      '<defs><pattern id="cf-hatch" width="6" height="6" patternUnits="userSpaceOnUse" patternTransform="rotate(45)"><rect width="6" height="6" class="cf-hb"/><line x1="0" y1="0" x2="0" y2="6" class="cf-hl"/></pattern></defs>'+
      g+cols+pmLine+vals+'</svg>';
    drawCfDetail(sel);
  }
  function drawCfDetail(key){
    var r=CF.find(function(x){return x.key===key;}),box=$('#cf-detail');if(!r||!box) return;
    var paid=r.received,carry=r.carry,tot=(paid||0)+(carry>0?carry:0);
    var pw=tot>0&&paid?paid/tot*100:0,cw=tot>0&&carry>0?carry/tot*100:0;
    var carryTxt=carry==null?'<b class="cf-na">not known</b><small>'+(r.prevName?esc(r.prevName)+' has no Remaining in column G':'no month before this one')+'</small>'
      :'<b'+(carry<0?' class="neg"':'')+'>'+esc(fmtS(carry))+'</b><small>'+esc(r.prevName)+'\u2019s Remaining (column G)'+(carry<0?': it ended short, so this month starts behind':'')+'</small>';
    box.innerHTML='<div class="cf-dh"><b>'+esc(ymName(key,true))+'</b>'+(r.kind==='open'?'<span class="pill">so far</span>':'')+'</div>'+
      '<div class="cf-in">'+
        '<div class="cf-in-t cf-paid" data-cf-month="'+key+'"><span><i class="sw cf-rc"></i>Paid this month</span>'+
          '<div class="cf-edit"><span class="fp-in"><span>Rs</span><input class="inline" inputmode="numeric" enterkeyhint="done" autocomplete="off" value="'+(paid!=null?esc(Math.round(paid).toLocaleString('en-US')):'')+'" placeholder="Not entered" aria-label="Paid in '+esc(ymName(key,true))+'"></span>'+
          '<button type="button" class="btn sm" data-cf-save>Save</button></div><small>'+(paid!=null?'from the Income tab · edit and save to change it':'enter what you were paid')+'</small></div>'+
        '<div class="cf-in-p">+</div>'+
        '<div class="cf-in-t cf-carry"><span><i class="sw cf-lo"></i>Left over from last month</span>'+carryTxt+'</div>'+
        '<div class="cf-in-p">=</div>'+
        '<div class="cf-in-t cf-tot"><span>To work with</span><b>'+(paid!=null||carry!=null?esc(fmt(tot)):'\u2013')+'</b><small>'+(paid&&carry>0?Math.round(cw)+'% of it carried over':'')+'</small></div>'+
      '</div>'+
      (tot>0?'<div class="cf-in-bar" role="img" aria-label="Paid '+esc(fmt(paid||0))+', left over '+esc(fmt(Math.max(0,carry||0)))+'"><i class="p" style="width:'+pw.toFixed(1)+'%"></i><i class="c" style="width:'+cw.toFixed(1)+'%"></i></div>':'');
  }
  function saveIncome(btn){
    var box=btn.closest('[data-cf-month]'),k=box.dataset.cfMonth,inp=$('input',box),v=amt(inp.value),E=window.LedgerEditor;
    if(v==null||!(v>0)){inp.focus();if(E) E.toast('Enter the amount you received.');return;}
    btn.disabled=true;
    (L.hasToken()?Promise.resolve():L.signIn()).then(function(){return L.saveIncome(+k.slice(0,4),+k.slice(5),v);}).then(function(){
      if(E) E.toast('Saved '+fmt(v)+' as received in '+ymName(k,true)+'.');
    }).catch(function(e){btn.disabled=false;if(E) E.toast(L.errMsg(e));});
  }

  // the chart is on Insights and the salary question on Forecast, so both are listened for on the page
  document.addEventListener('click',function(e){
    if(!e.target.closest) return;
    var c=e.target.closest('[data-cf]'),sv=e.target.closest('[data-cf-save]');
    if(e.target.closest('[data-cf-all]')){load().cfAll=load().cfAll!==true;save();drawCf();return;}
    if(sv) saveIncome(sv); else if(c){load().cfSel=c.dataset.cf;save();drawCf();}
  });
  document.addEventListener('keydown',function(e){
    var f=e.key==='Enter'&&e.target.closest&&e.target.closest('[data-cf-month]');
    if(f){e.preventDefault();saveIncome($('[data-cf-save]',f));}
  });

  // ---------------------------------------------------------------- savings outlook
  /* Where Pay myself goes over the coming months. Each month: salary in, then Mama,
     Touheed, bills and the month's spending out; what is left is added to Pay myself.
     Spending starts from this month's plan above (your caps, essentials, InDrive and
     bills, scaled to a month) and moves up or down with the level you pick. Around
     that, 3,000 simulated futures: each month's everyday spending is scaled by how
     much one of your past months ran over or under your average (resampled), and
     one-off buys of Rs 10,000 or more turn up as often, and as big, as they have. */
  var OSIMS=3000,MDAYS=30.4;
  var LEVELS=[{k:'lower',t:'Lower',f:0.9,s:'−10%'},{k:'same',t:'Same',f:1,s:'as now'},{k:'higher',t:'Higher',f:1.1,s:'+10%'}];
  function rng(seed){var a=seed>>>0;return function(){a=(a+0x6D2B79F5)>>>0;var t=a;t=Math.imul(t^(t>>>15),t|1);t^=t+Math.imul(t^(t>>>7),t|61);return ((t^(t>>>14))>>>0)/4294967296;};}
  function poisson(lam,r){if(lam<=0) return 0;var Lm=Math.exp(-lam),k=0,p=1;do{k++;p*=r();}while(p>Lm&&k<40);return k-1;}
  function q(sorted,p){if(!sorted.length) return 0;var i=(sorted.length-1)*p,lo=Math.floor(i),hi=Math.ceil(i);return sorted[lo]+(sorted[hi]-sorted[lo])*(i-lo);}
  function ymOf(day){var d=new Date(day*DAY);return d.getUTCFullYear()+'-'+('0'+(d.getUTCMonth()+1)).slice(-2);}
  // the coming payday cycles: the one starting next payday, then one a month
  function months(n){
    var d=new Date(R.pay*DAY),out=[];
    for(var m=0;m<n;m++){
      var day=Math.round(Date.UTC(d.getUTCFullYear(),d.getUTCMonth()+m,Logic.PAYDAY_DOM)/DAY),dd=new Date(day*DAY);
      out.push({day:day,ym:ymOf(day),name:MON[dd.getUTCMonth()],year:dd.getUTCFullYear()});
    }
    return out;
  }
  function oInputs(){
    var s=load();
    return {base:s.base!=null?s.base:130000,next:s.next&&s.next.id===R.id?s.next.amt:null,
      level:s.level||'same',hz:s.hz===12?12:6,lumps:s.lumps!==false,planned:s.planned||[],inflows:s.inflows||[],shopLimit:s.shopLimit!=null?s.shopLimit:null,
      lumpLimit:s.lumpLimit!=null?s.lumpLimit:null,groomAlt:s.groomAlt!==false,essDef:essDef(),
      ess:{laundry:s.essF&&s.essF.laundry!=null?s.essF.laundry:essDef().laundry,groom:s.essF&&s.essF.groom!=null?s.essF.groom:essDef().groom}};
  }
  /* laundry and toiletries in a coming month: yours to set, separate from this month's budget. Laundry starts at your
     average month; toiletries at what a month you bought them usually cost (they come every other month by default) */
  function essDef(){
    var h=R.hist,bought=h.filter(function(x){return x.ess.groom>0;});
    return {laundry:r100(perDay(h,function(x){return x.ess.laundry;})*MDAYS),
      groom:r100(bought.length?mean(bought.map(function(x){return x.ess.groom/x.len*MDAYS;})):0)};
  }
  // one month of spending, from this month's plan
  function monthPlan(I,C){
    var k=MDAYS/R.days,food=I.mode==='food';
    var bills=R.bills.reduce(function(a,b){return a+(b.amt||0);},0);
    var parts={
      food:!food&&I.foodCap!=null?I.foodCap*k:R.usual.food*MDAYS,
      shop:food&&I.shopCap!=null?I.shopCap*k:R.usual.shop*MDAYS,
      ess:oInputs().ess.laundry+oInputs().ess.groom,ride:R.ride.month};
    var fee=function(p){return I.fees[p.key]!=null?I.fees[p.key]:p.fee;};
    return {bills:bills,parts:parts,variable:parts.food+parts.shop+parts.ess+parts.ride,
      mama:fee(PEOPLE[1]),touheed:fee(PEOPLE[0]),
      foodSrc:!food&&I.foodCap!=null?'your cap':'your usual',shopSrc:food&&I.shopCap!=null?'your cap':'your usual'};
  }
  // the projection starts from this cycle's Pay myself (less any advance paid from it);
  // the next payday's salary is then added and that month's expenses taken off
  // the outlook builds on this month's likely Pay myself: the recommended one when the budget overflows
  function startBalance(I,C){
    return {bal:C.rec,dip:C.rec-C.kept};
  }
  /* Shopping each month: you try to stay under your limit, so most months land
     somewhere between 40% and all of it (more often near the top), and about one
     month in ten goes a little over, by up to a fifth. */
  var SHOP_OVER=0.1;
  function drawShop(limit,r){
    if(!(limit>0)) return 0;
    return r()<SHOP_OVER?limit*(1+0.2*r()):limit*(0.4+0.6*Math.pow(r(),0.6));
  }
  function shopMean(limit){return limit>0?limit*((1-SHOP_OVER)*(0.4+0.6/1.6)+SHOP_OVER*1.1):0;}
  function simulate(I,C){
    var O=oInputs(),P=monthPlan(I,C),lv=LEVELS.find(function(x){return x.k===O.level;}).f;
    // the limit you set, or your usual shopping for a month to start with
    var limit=O.shopLimit!=null?O.shopLimit:Math.ceil(P.parts.shop/1000)*1000,other=(P.variable-P.parts.shop)*lv;
    var H=O.hz,M=months(12).slice(0,H),st0=startBalance(I,C);
    var plan={};O.planned.forEach(function(p){if(p.amt>0) plan[p.ym]=(plan[p.ym]||0)+p.amt;});
    // money you expect on top of salary (a bonus, a loan paid back), added in its month
    var inflow={};O.inflows.forEach(function(p){if(p.amt>0) inflow[p.ym]=(inflow[p.ym]||0)+p.amt;});
    var advT=(I.adv.touheed||{}).amt||0,advM=(I.adv.mama||{}).amt||0;
    // how each past month's everyday spending ran against the average
    // (shopping is drawn on its own below, so it is left out here)
    var per=R.hist.map(function(x){return (x.vari-x.shop)/x.len;}),avg=mean(per)||1;
    var ratios=per.map(function(v){return v/avg;});
    var lumps=[];R.hist.forEach(function(x){lumps=lumps.concat(x.lumps);});
    var lam=O.lumps?lumps.length/R.hist.length:0;
    // with a limit of your own, a surprise month costs a random amount up to it, as often as they have happened
    var pSurprise=1-Math.exp(-lam),lumpLim=O.lumps&&O.lumpLimit>0?O.lumpLimit:null;
    var surprise=function(r){
      if(lumpLim!=null) return r()<pSurprise?lumpLim*(0.3+0.7*r()):0;
      var l=0,n=poisson(lam,r);for(var k=0;k<n;k++) l+=lumps[Math.floor(r()*lumps.length)];return l;
    };
    // toiletries every other month: counted from the last cycle you bought them
    // a toiletries month costs what you set for coming months; this cycle's own budget only says whether it has them
    var g=(R.ess.filter(function(e){return e.key==='groom';})[0]||{}).amt||0,gMonth=O.ess.groom*lv,since=1;
    var grRe=ESS.filter(function(e){return e.k==='groom';})[0].re;
    // this cycle has toiletries if they are logged already or planned in its budget, so the next one skips them
    if(g>0||R.cur.tx.some(function(t){return t.amt>0&&(t.cat==='toiletries'||grRe.test((t.name+' '+t.desc).toLowerCase()));})) since=0;
    else for(var hi=R.hist.length-1;hi>=0;hi--){if(R.hist[hi].ess.groom>0){since=R.hist.length-hi;break;}}
    // one realistic shopping figure per month for the table, the same each time you look
    var rt=rng(R.id*17+7);
    var rows=M.map(function(m,i){
      var sal=i===0&&O.next!=null?O.next:O.base;
      var mama=Math.max(0,P.mama-(i===0?advM:0)),tou=Math.max(0,P.touheed-(i===0?advT:0));
      var shop=r100(drawShop(limit,rt));
      var groom=!O.groomAlt||(since+i+1)%2===0?gMonth:0,spend=other-gMonth+groom;
      return {m:m,salary:sal,mama:mama,touheed:tou,bills:P.bills,spend:spend,groom:groom,shop:shop,planned:plan[m.ym]||0,inflow:inflow[m.ym]||0,
        save:sal+(inflow[m.ym]||0)-mama-tou-P.bills-spend-shop-(plan[m.ym]||0)};
    });
    var planMonthly=O.base-P.mama-P.touheed-P.bills-other+(O.groomAlt?gMonth/2:0)-shopMean(limit);
    var r=rng(R.id*31+H),paths=[];for(var j=0;j<H;j++) paths.push([]);
    for(var s=0;s<OSIMS;s++){
      var bal=st0.bal;
      for(var i=0;i<H;i++){
        var row=rows[i],v=row.spend*ratios[Math.floor(r()*ratios.length)],l=surprise(r);
        var sv=row.salary+row.inflow-row.mama-row.touheed-row.bills-v-drawShop(limit,r)-l-row.planned;
        bal+=sv;paths[i].push(bal);
      }
    }
    var asc=function(a,b){return a-b;};
    var band=paths.map(function(a){a.sort(asc);return {p10:q(a,0.1),p25:q(a,0.25),p50:q(a,0.5),p75:q(a,0.75),p90:q(a,0.9)};});
    // saved each month is the step between likely balances, so last month's Pay myself plus this month's saving is this month's Pay myself
    /* the likely path is each month's plan less the surprise buys you can expect in a month: a share of your
       limit when you set one (never more than it), otherwise your history. Ups and downs average out, so they
       widen the range but do not move this path; each month's saving is exactly the step to the next. */
    var expSurprise=!O.lumps?0:lumpLim!=null?pSurprise*lumpLim*0.65:lam*(lumps.length?mean(lumps):0),cum=r100(st0.bal);
    /* each month gets its own figure for ups and downs and surprise buys, anywhere from the limit under plan to the
       limit over it (your typical surprise buy when no limit is set). It leans over plan just enough that, month
       after month, it averages out to the surprise buys you can expect, and stays the same each time you look. */
    var bound=O.lumps?(lumpLim!=null?lumpLim:(lumps.length?mean(lumps):0)):0;
    var ex=bound>0?Math.min(0.95,expSurprise/bound):0,a=2/(1+ex)-1,rs=rng(R.id*13+5);
    rows.forEach(function(row,i){
      row.surprise=bound>0?r100(bound*(2*Math.pow(rs(),a)-1)):0;
      row.saveP50=r100(row.save-row.surprise);cum+=row.saveP50;band[i].p50=cum;
    });
    return {O:O,P:P,lv:lv,rows:rows,band:band,start:st0,expSurprise:expSurprise,gMonth:gMonth,plan:plan,inflow:inflow,lam:lam,pSurprise:pSurprise,lumpLim:lumpLim,lumpAvg:lumps.length?mean(lumps):0,spread:ratios,limit:limit,planMonthly:planMonthly};
  }

  // planned expenses and planned money in: one list each, shown (and editable) in the outlook and in the lab
  function planRows(kind){
    var O=oInputs(),M=months(12),inflow=kind==='inflows',ph=inflow?'From where':'What for';
    var opts=function(sel){return M.map(function(m){return '<option value="'+m.ym+'"'+(m.ym===sel?' selected':'')+'>'+m.name+' '+m.year+'</option>';}).join('');};
    return (inflow?O.inflows:O.planned).map(function(p,j){
      return '<div class="fp-row ol-plan'+(inflow?' ol-inflow':'')+'" data-plan="'+j+'" data-kind="'+kind+'"><select class="inline ol-m" aria-label="Month">'+opts(p.ym)+'</select>'+
        '<div class="fp-name"><input class="inline fp-lbl" value="'+esc(p.label||'')+'" placeholder="'+ph+'" aria-label="'+ph+'"></div>'+
        money(p.amt)+'<button type="button" class="x fp-del" aria-label="Remove">&times;</button></div>';
    }).join('');
  }
  function outlookView(){
    var O=oInputs(),M=months(12),nm=M[0],s=load();
    var lvSeg='<div class="seg fp-seg" role="group" aria-label="Spending in the coming months">'+LEVELS.map(function(x){
      return '<button type="button" data-level="'+x.k+'" aria-pressed="'+(O.level===x.k)+'">'+x.t+'<small>'+x.s+'</small></button>';}).join('')+'</div>';
    var hz='<div class="seg sm" role="group" aria-label="How far ahead"><button type="button" data-hz="6" aria-pressed="'+(O.hz===6)+'">6 months</button><button type="button" data-hz="12" aria-pressed="'+(O.hz===12)+'">12 months</button></div>';
    var opts=function(sel){return M.map(function(m){return '<option value="'+m.ym+'"'+(m.ym===sel?' selected':'')+'>'+m.name+' '+m.year+'</option>';}).join('');};
    var planned=planRows('planned'),inflows=planRows('inflows');
    return '<section class="pnl ol" id="fp-out"><header class="pnl-h"><span class="pnl-t"><i class="pnl-dot"></i>Savings outlook</span><span class="pnl-m">where Pay myself is heading</span><span class="pnl-tools">'+hz+'<button type="button" class="btn sm ol-fsb" data-olfs="1" aria-label="Open the chart full screen" title="Full screen">⤢</button></span></header><div class="pnl-b">'+
      '<div class="ol-in">'+
        '<div class="fld" data-out="base"><span class="lbl">Base salary</span>'+money(O.base)+'</div>'+
        '<div class="fld" data-out="next"><span class="lbl">Salary on 20 '+esc(nm.name)+'</span>'+money(O.next,'','Same as base')+'</div>'+
        '<div class="fld" data-out="shop"><span class="lbl">Shopping limit a month</span>'+money(O.shopLimit,'','Your usual')+'<small class="ol-hint" id="ol-shop-hint"></small></div>'+
        '<div class="fld"><span class="lbl">Spending in the coming months, against this month</span>'+lvSeg+'</div>'+
      '</div>'+
      '<div class="ol-stats" id="ol-stats"></div>'+
      '<div class="ol-fsw'+(olFS?' on':'')+'" id="ol-fsw" role="'+(olFS?'dialog':'group')+'" aria-label="Savings outlook chart">'+
        '<div class="ol-fsh"><b>Savings outlook</b><span class="ol-fsn">drag across the chart to see each month<span class="ol-rot"> · turn your phone sideways for a wider view</span></span>'+hz+'<button type="button" class="btn sm" data-olfs="0" aria-label="Close full screen">✕</button></div>'+
      '<div class="ol-chart" id="ol-chart"></div>'+
      '<div class="legend sm"><span><i class="sw ol-actsw"></i>Recorded Pay myself</span><span><i class="sw c1"></i>Most likely</span><span><i class="sw ol-plsw2"></i>Your savings plan</span><span><i class="sw ol-bandsw"></i>Likely range (8 in 10 futures)</span><span><i class="sw ol-plansw"></i>Planned expense</span><span><i class="sw ol-insw"></i>Planned money in</span></div>'+
      '</div>'+
      '<p class="ol-month" id="ol-hist"></p><p class="ol-month" id="ol-month"></p>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Planned and surprise expenses</span><label class="fp-logged ol-lumps" data-out="lumps"><input type="checkbox"'+(O.lumps?' checked':'')+'> Allow for surprise buys</label></div>'+
        '<div class="ol-opts"><div class="fld" data-out="lumplim"><span class="lbl">Surprise buys limit a month</span>'+money(O.lumpLimit,'','From your history')+'</div>'+
          '<div class="fld" data-out="essf-laundry"><span class="lbl">Laundry, coming months</span>'+money(s.essF&&s.essF.laundry!=null?s.essF.laundry:null,'',fmt(O.essDef.laundry).replace(/^Rs\s*/,''))+'</div>'+
          '<div class="fld" data-out="essf-groom"><span class="lbl">Toiletries, a month you buy them</span>'+money(s.essF&&s.essF.groom!=null?s.essF.groom:null,'',fmt(O.essDef.groom).replace(/^Rs\s*/,''))+'</div>'+
          '<label class="fp-logged" data-out="groom"><input type="checkbox"'+(O.groomAlt?' checked':'')+'> Toiletries every other month</label></div>'+
        planned+'<div class="fp-foot"><button type="button" class="btn sm" data-add="plan">+ Add planned expense</button><span class="fp-tot" id="ol-lumpnote"></span></div></div>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Planned money in</span><small class="ol-hint">on top of salary: a bonus, a loan paid back, a gift</small></div>'+
        inflows+'<div class="fp-foot"><button type="button" class="btn sm" data-add="inflow">+ Add planned money in</button><span class="fp-tot" id="ol-innote"></span></div></div>'+
      '<details class="notes ol-tbl"><summary>Month by month</summary><div class="tbl-w"><table class="tbl" id="ol-table"></table></div></details>'+
    '</div></section>';
  }

  // ---------------------------------------------------------------- future lab
  /* A playground on top of the outlook: levers change everyday habits, pay and one-off buys, and the lab shows
     the outlook's most likely Pay myself next to the same future with those changes. Each lever moves a month's
     saving by a fixed amount, so the tweaked path is the likely path plus the running total of those amounts. */
  var LAB0={food:0,shop:0,ride:0,sur:0,mama:0,touheed:0,bills:0,ess:0,sal:0,salFrom:0};
  var LAB_KEYS=['food','shop','ride','sur','mama','touheed','bills','ess'];
  var labS=null,labPrev=null,labAnim=0;
  function labIn(){
    var s=load(),L=Object.assign({},LAB0,s.lab||{});
    // the single one-off buy of the first version becomes the first in the list
    // one-off buys from earlier versions of the lab become planned expenses, so the outlook sees them too
    var old=(Array.isArray(L.ones)?L.ones:[]).concat(L.one>0&&L.oneYm?[{ym:L.oneYm,label:'',amt:L.one}]:[]).filter(function(o){return o&&o.amt>0&&o.ym;});
    if(old.length||'ones' in (s.lab||{})||'one' in (s.lab||{})){
      s.planned=(s.planned||[]).concat(old.map(function(o){return {ym:o.ym,label:o.label||'One-off buy',amt:o.amt};}));
      if(s.lab){delete s.lab.ones;delete s.lab.one;delete s.lab.oneYm;}save();
    }
    delete L.ones;delete L.one;delete L.oneYm;
    return L;
  }
  function labView(){
    var L=labIn(),M=months(12);
    var sl=function(k,lbl,min,max,step,unit){
      return '<label class="lab-sl" data-lab="'+k+'"><span class="lab-sl-h"><b>'+lbl+'</b><output id="lab-o-'+k+'"></output></span>'+
        '<input type="range" min="'+min+'" max="'+max+'" step="'+step+'" value="'+L[k]+'" aria-label="'+esc(lbl)+'"><small id="lab-s-'+k+'"></small></label>';
    };
    var mo=function(k,sel,none){return '<select class="inline lab-m" data-labm="'+k+'" aria-label="Month">'+(none?'<option value="">'+none+'</option>':'')+M.map(function(m,i){var v=k==='salFrom'?String(i):m.ym;return '<option value="'+v+'"'+(String(sel)===v?' selected':'')+'>'+m.name+' '+m.year+'</option>';}).join('')+'</select>';};
    return '<section class="pnl lab" id="fp-lab"><header class="pnl-h"><span class="pnl-t"><i class="pnl-dot"></i>Future lab</span><span class="pnl-m">pull a lever and watch your future move</span>'+
      '<span class="pnl-tools"><button type="button" class="btn ghost sm" data-labreset>Reset levers</button></span></header><div class="pnl-b">'+
      '<div class="lab-top"><div class="lab-delta"><span class="lbl" id="lab-dk"></span><b id="lab-d"></b><small id="lab-ds"></small></div>'+
        '<div class="lab-mile" id="lab-mile"></div></div>'+
      '<div class="lab-chart" id="lab-chart"></div>'+
      '<div class="legend sm"><span><i class="sw lab-basesw"></i>As things are</span><span><i class="sw lab-tweaksw"></i>With your changes</span><span><i class="sw lab-gainsw"></i>Difference</span></div>'+
      '<div class="lab-grid"><div class="lab-levers"><div class="lab-h">Levers</div>'+
        sl('food','Food','-100','100','5')+sl('shop','Shopping','-100','100','5')+sl('ride','InDrive','-100','100','5')+sl('sur','Surprise buys','-100','100','5')+
        '<div class="lab-h lab-h2">Fixed costs</div>'+
        sl('mama','Groceries (to Mama)','-100','100','5')+sl('touheed','Transport (to Touheed)','-100','100','5')+sl('bills','Bills and subscriptions','-100','100','5')+sl('ess','Laundry and toiletries','-100','100','5')+
        '<div class="lab-h lab-h2">Pay</div>'+
        '<div class="lab-row">'+sl('sal','Pay','-30','50','1')+'<span class="lab-from">from '+mo('salFrom',L.salFrom)+'</span></div>'+
        '<div class="lab-h lab-h2">Planned expenses <small id="lab-pl-t"></small></div><div class="lab-plans">'+planRows('planned')+'<button type="button" class="btn sm" data-add="plan">+ Add planned expense</button></div>'+
        '<div class="lab-h lab-h2 lab-h-in">Planned money in <small id="lab-in-t"></small></div><div class="lab-plans">'+planRows('inflows')+'<button type="button" class="btn sm" data-add="inflow">+ Add planned money in</button></div>'+
        '<p class="fc-note">The same lists as in the savings outlook: change one and both move. They are part of both futures, so they shape the lines rather than the gap between them.</p>'+
      '</div><div class="lab-side"><div class="lab-h">Saved each month <small>with your levers as they are</small></div>'+
        '<div class="lab-sv-top" id="lab-sv-top"></div><div class="lab-jars" id="lab-jars"></div>'+
        '<div class="legend sm"><span><i class="sw lab-jarsw"></i>Saved with your changes</span><span><i class="sw lab-ghostsw"></i>Saved as things are</span><span><i class="sw lab-negsw"></i>Taken from Pay myself</span></div></div></div>'+
    '</div></section>';
  }
  function labModel(S){
    var L=labIn(),O=S.O,P=S.P,lv=S.lv,rows=S.rows,H=rows.length;
    var ess=P.parts.ess*lv-(O.groomAlt?S.gMonth/2:0);
    var base={food:P.parts.food*lv,shop:shopMean(S.limit),ride:P.parts.ride*lv,sur:S.expSurprise,mama:P.mama,touheed:P.touheed,bills:P.bills,ess:ess};
    var M=months(12).slice(0,H),pay=O.base;
    var d=M.map(function(m,i){
      var x=-LAB_KEYS.reduce(function(a,k){return a+base[k]*L[k];},0)/100;
      if(i>=L.salFrom) x+=rows[i].salary*L.sal/100;
      return x;
    });
    var bp=S.band.map(function(b){return b.p50;}),tp=[],c=0;
    bp.forEach(function(v,i){c+=d[i];tp.push(v+c);});
    // a typical month after the changes, on base pay (with the pay change once it applies)
    var spend={};LAB_KEYS.forEach(function(k){spend[k]=base[k]*(1+L[k]/100);});
    var salT=pay*(1+L.sal/100);
    var plTot=M.reduce(function(a,m){return a+(S.plan[m.ym]||0);},0),inTot=M.reduce(function(a,m){return a+(S.inflow[m.ym]||0);},0);
    return {L:L,S:S,base:base,d:d,bp:bp,tp:tp,M:M,start:S.start.bal,spend:spend,sal:salT,monthly:mean(d),plan:S.plan,inflow:S.inflow,plTot:plTot,inTot:inTot};
  }
  function drawLab(S){
    if(S) labS=S;S=labS;var box=$('#lab-chart');if(!box||!S) return;
    var X=labModel(S),L=X.L,H=X.bp.length,end=H-1;
    // lever readouts
    var pc=function(v){return (v>0?'+':'')+v+'%';};
    var set=function(k,o,sm){var a=$('#lab-o-'+k),b=$('#lab-s-'+k);if(a) a.textContent=o;if(b) b.textContent=sm;};
    set('food',pc(L.food),fmt(r100(X.spend.food))+' a month');
    set('shop',pc(L.shop),fmt(r100(X.spend.shop))+' a month');
    set('ride',pc(L.ride),fmt(r100(X.spend.ride))+' a month');
    set('sur',pc(L.sur),fmt(r100(X.spend.sur))+' a month on average');
    set('mama',pc(L.mama),fmt(r100(X.spend.mama))+' a month');
    set('touheed',pc(L.touheed),fmt(r100(X.spend.touheed))+' a month');
    set('bills',pc(L.bills),fmt(r100(X.spend.bills))+' a month');
    set('ess',pc(L.ess),fmt(r100(X.spend.ess))+' a month on average');
    set('sal',pc(L.sal),fmt(r100(X.sal))+' a month');
    // headline: the difference at the end, counted up
    var gap=X.tp[end]-X.bp[end],when=X.M[end].name+' '+X.M[end].year;
    $('#lab-dk').textContent='By '+when;
    var db=$('#lab-d');db.className=gap>=0?'up':'down';
    tweenNum(db,gap,function(v){return (v>=0?'+':'−')+fmt(Math.abs(r100(v)));});
    $('#lab-ds').innerHTML=Math.abs(gap)<100?'pull a lever below to see what changes':'Pay myself '+esc(fmt(r100(X.tp[end])))+' instead of '+esc(fmt(r100(X.bp[end])))+' · '+(X.monthly>=0?'+':'−')+esc(fmt(Math.abs(r100(X.monthly))))+' a month on average';
    // milestone: your goal, or the next round 50k past where things are heading now
    var s=load(),goal=s.goal>0?s.goal:Math.ceil((Math.max(X.bp[end],X.start)+1)/50000)*50000;
    var hit=function(p){for(var i=0;i<p.length;i++) if(p[i]>=goal) return i;return -1;};
    var hb=hit(X.bp),ht=hit(X.tp),nm=function(i){return i<0?'not within '+H+' months':X.M[i].name+' '+X.M[i].year;};
    var sh=hb>=0&&ht>=0?hb-ht:ht>=0?null:hb>=0?-99:'none';
    $('#lab-mile').innerHTML='<span class="lbl">'+(s.goal>0?'Your goal':'Next milestone')+' · '+esc(fmt(goal))+'</span>'+
      '<div class="lab-ms"><span>Now <b>'+esc(nm(hb))+'</b></span><i>→</i><span>Tweaked <b>'+esc(nm(ht))+'</b></span></div>'+
      '<small>'+(sh==='none'?'neither gets there in '+H+' months: pull harder, or look 12 months ahead in the outlook':sh===null?'only reachable with your changes':sh===-99?'out of reach with your changes':sh>0?sh+' month'+(sh===1?'':'s')+' sooner':sh<0?(-sh)+' month'+(sh===-1?'':'s')+' later':'same month')+'</small>';
    // two futures, animated from the previous tweak
    var from=labPrev&&labPrev.length===H?labPrev:X.tp.slice();labPrev=X.tp.slice();
    var t0=performance.now();cancelAnimationFrame(labAnim);
    var frame=function(now){var k=Math.min(1,(now-t0)/320),e=1-Math.pow(1-k,3);
      drawLabChart(box,X,X.tp.map(function(v,i){return from[i]+(v-from[i])*e;}),goal);
      if(k<1) labAnim=requestAnimationFrame(frame);};
    labAnim=requestAnimationFrame(frame);
    labJars(X);
    var pt0=$('#lab-pl-t'),it0=$('#lab-in-t');
    if(pt0) pt0.textContent=X.plTot?'\u2212'+fmt(X.plTot)+' over '+H+' months':'';
    if(it0) it0.textContent=X.inTot?'+'+fmt(X.inTot)+' over '+H+' months':'';
  }
  function tweenNum(el,to,f){
    var from=+el.dataset.v||0,t0=performance.now();el.dataset.v=to;cancelAnimationFrame(el._a||0);
    var step=function(now){var k=Math.min(1,(now-t0)/320),e=1-Math.pow(1-k,3);el.textContent=f(from+(to-from)*e);if(k<1) el._a=requestAnimationFrame(step);};
    el._a=requestAnimationFrame(step);
  }
  function drawLabChart(box,X,tp,goal){
    var W=Math.max(300,box.clientWidth),Hh=W<520?210:250,pl=48,pr=14,pt=16,pb=26,iw=W-pl-pr,ih=Hh-pt-pb,N=tp.length;
    var all=[X.start].concat(X.bp,tp),lo=Math.min.apply(null,all),hi=Math.max.apply(null,all.concat([goal<=Math.max.apply(null,all)*1.15?goal:0]));
    var pad=(hi-lo)*0.12||10000;lo-=pad;hi+=pad;
    var x=function(i){return pl+iw*(i+1)/N;},y=function(v){return pt+ih*(1-(v-lo)/(hi-lo));},x0=pl;
    var line=function(p){return 'M'+x0+','+y(X.start).toFixed(1)+p.map(function(v,i){return 'L'+x(i).toFixed(1)+','+y(v).toFixed(1);}).join('');};
    // the gap between the two futures, month by month: green where your changes are ahead, red where behind
    // (a month where the lines cross is split at the crossing)
    var area='',px=[x0].concat(tp.map(function(v,i){return x(i);})),pt2=[X.start].concat(tp),pb2=[X.start].concat(X.bp);
    for(var j=1;j<px.length;j++){
      var d0=pt2[j-1]-pb2[j-1],d1=pt2[j]-pb2[j],seg=function(xa,ta,ba,xb,tb,bb,up){return '<path class="lab-area '+(up?'up':'down')+'" d="M'+xa.toFixed(1)+','+y(ta).toFixed(1)+'L'+xb.toFixed(1)+','+y(tb).toFixed(1)+'L'+xb.toFixed(1)+','+y(bb).toFixed(1)+'L'+xa.toFixed(1)+','+y(ba).toFixed(1)+'Z"/>';};
      if(d0*d1<0){var f=d0/(d0-d1),xc=px[j-1]+(px[j]-px[j-1])*f,vc=pb2[j-1]+(pb2[j]-pb2[j-1])*f;
        area+=seg(px[j-1],pt2[j-1],pb2[j-1],xc,vc,vc,d0>0)+seg(xc,vc,vc,px[j],pt2[j],pb2[j],d1>0);}
      else area+=seg(px[j-1],pt2[j-1],pb2[j-1],px[j],pt2[j],pb2[j],d0+d1>=0);
    }
    var g='';for(var t=0;t<=4;t++){var v=lo+(hi-lo)*t/4;g+='<line class="ol-grid" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+y(v).toFixed(1)+'" y2="'+y(v).toFixed(1)+'"/><text class="ol-ax" x="'+(pl-6)+'" y="'+(y(v)+3.5).toFixed(1)+'" text-anchor="end">'+esc(K(v))+'</text>';}
    var gl=goal>=lo&&goal<=hi?'<line class="lab-goal" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+y(goal).toFixed(1)+'" y2="'+y(goal).toFixed(1)+'"/><text class="lab-goalt" x="'+(W-pr)+'" y="'+(y(goal)-5).toFixed(1)+'" text-anchor="end">'+esc(K(goal))+'</text>':'';
    var step=Math.max(1,Math.ceil(N*44/iw)),xl='<text class="ol-ax" x="'+x0+'" y="'+(Hh-6)+'" text-anchor="start">Now</text>';
    X.M.forEach(function(m,i){if((i+1)%step&&i!==N-1) return;xl+='<text class="ol-ax" x="'+x(i).toFixed(1)+'" y="'+(Hh-6)+'" text-anchor="'+(i===N-1?'end':'middle')+'">'+esc(m.name)+'</text>';});
    var dots=tp.map(function(v,i){return '<circle class="lab-dot" cx="'+x(i).toFixed(1)+'" cy="'+y(v).toFixed(1)+'" r="'+(i===N-1?4.5:2.5)+'"/>';}).join('')+
      // planned expenses (red) and planned money in (green), as set in the outlook
      X.M.map(function(m,i){var a=X.plan[m.ym]||0,b=X.inflow[m.ym]||0;if(!a&&!b) return '';var cx=x(i).toFixed(1),o='<line class="lab-onel'+(a?'':' in')+'" x1="'+cx+'" x2="'+cx+'" y1="'+pt+'" y2="'+(pt+ih)+'"/>';
        if(a) o+='<text class="lab-onet" x="'+cx+'" y="'+(pt+ih-4)+'" text-anchor="middle">\u2212'+esc(K(a))+'</text>';
        if(b) o+='<text class="lab-onet in" x="'+cx+'" y="'+(pt+ih-(a?17:4))+'" text-anchor="middle">+'+esc(K(b))+'</text>';
        return o;}).join('');
    box.innerHTML='<svg width="'+W+'" height="'+Hh+'" viewBox="0 0 '+W+' '+Hh+'" role="img" aria-label="Pay myself as things are and with your changes">'+
      '<defs><linearGradient id="lab-g" x1="0" x2="0" y1="0" y2="1"><stop offset="0" stop-color="var(--lab-tw)" stop-opacity=".35"/><stop offset="1" stop-color="var(--lab-tw)" stop-opacity="0"/></linearGradient></defs>'+
      g+gl+area+
      '<path class="lab-base" d="'+line(X.bp)+'"/><path class="lab-tw" d="'+line(tp)+'"/>'+dots+
      '<circle class="ol-dot" cx="'+x0+'" cy="'+y(X.start).toFixed(1)+'" r="4"/>'+xl+
      '<rect class="ol-hit lab-hit" x="'+pl+'" y="0" width="'+iw+'" height="'+(pt+ih)+'"/></svg>';
    var hit=$('.lab-hit',box);
    var mv=function(e){var rc=box.getBoundingClientRect(),i=Math.max(0,Math.min(N-1,Math.round((e.clientX-rc.left-pl)/iw*N)-1));
      var dd=tp[i]-X.bp[i];
      var Oi=oInputs(),on=Oi.planned.filter(function(o){return o.ym===X.M[i].ym&&o.amt>0;}).map(function(o){return '<br>Planned: '+esc(o.label||'expense')+' \u2212'+esc(fmt(o.amt));})
        .concat(Oi.inflows.filter(function(o){return o.ym===X.M[i].ym&&o.amt>0;}).map(function(o){return '<br>Money in: '+esc(o.label||'money in')+' +'+esc(fmt(o.amt));}));
      if(UIref) UIref.showTip('<div class="tt-h">'+esc(X.M[i].name+' '+X.M[i].year)+'</div><div class="tt-b">As things are '+esc(fmt(r100(X.bp[i])))+'<br>With your changes <b>'+esc(fmt(r100(tp[i])))+'</b><br>'+(dd>=0?'+':'\u2212')+esc(fmt(Math.abs(r100(dd))))+
        on.join('')+'</div>',e.clientX,e.clientY);};
    hit.addEventListener('pointermove',mv);hit.addEventListener('pointerdown',mv);
    hit.addEventListener('pointerleave',function(){if(UIref) UIref.hideTip();});
  }
  /* each month's saving with the levers: how much Pay myself grows that month on the tweaked path (and on the
     path as things are, for the faint marker). Jars share one scale; a month that takes from Pay myself drains below the line */
  function labJars(X){
    var box=$('#lab-jars');if(!box) return;
    var H=X.tp.length,sv=[],bs=[];
    for(var i=0;i<H;i++){sv.push(X.tp[i]-(i?X.tp[i-1]:X.start));bs.push(X.bp[i]-(i?X.bp[i-1]:X.start));}
    var pos=Math.max.apply(null,sv.concat(bs).concat([1])),neg=Math.max(0,-Math.min.apply(null,sv.concat(bs).concat([0]))),rng=pos+neg,zero=neg/rng*100;
    var pay=X.M.map(function(m,i){return X.S.rows[i].salary*(i>=X.L.salFrom?1+X.L.sal/100:1)+(X.inflow[m.ym]||0);});
    var avg=mean(sv),avgB=mean(bs),tot=sv.reduce(function(a,v){return a+v;},0),share=avg/mean(pay)*100;
    var hi=sv.indexOf(Math.max.apply(null,sv)),lo=sv.indexOf(Math.min.apply(null,sv));
    $('#lab-sv-top').innerHTML='<div class="lab-sv-big"><b class="'+(avg>=0?'up':'down')+'" id="lab-sv-avg"></b><span>a month on average · <em>'+Math.round(share)+'%</em> of what comes in</span></div>'+
      '<div class="lab-sv-meta"><span>'+(Math.abs(avg-avgB)<100?'same as now':(avg>avgB?'+':'−')+esc(fmt(Math.abs(r100(avg-avgB))))+' a month '+(avg>avgB?'more':'less')+' than now')+'</span>'+
      '<span>'+esc(fmt(r100(tot)))+' over '+H+' months</span>'+
      '<span>best '+esc(X.M[hi].name)+' '+esc(K(sv[hi]))+' · leanest '+esc(X.M[lo].name)+' '+esc(K(sv[lo]))+'</span></div>';
    tweenNum($('#lab-sv-avg'),avg,function(v){return (v<0?'−':'')+fmt(Math.abs(r100(v)));});
    var make=!box.children.length||box.children.length!==H;
    if(make) box.innerHTML=X.M.map(function(m){return '<div class="jar"><b class="jar-v"></b><div class="jar-g"><i class="jar-z"></i><i class="jar-f"></i><i class="jar-gh"></i></div><span class="jar-m">'+esc(m.name)+'</span><small class="jar-p"></small></div>';}).join('');
    $$('.jar',box).forEach(function(j,i){
      var v=sv[i],b=bs[i],f=$('.jar-f',j),gh=$('.jar-gh',j);
      j.classList.toggle('neg',v<0);
      $('.jar-z',j).style.bottom=zero+'%';
      f.style.bottom=(v>=0?zero:zero-(-v)/rng*100)+'%';f.style.height=(Math.abs(v)/rng*100)+'%';
      gh.style.bottom=(zero+b/rng*100)+'%';
      $('.jar-v',j).textContent=(v<0?'−':'')+K(Math.abs(v));
      var sg=function(x){return (x<0?'\u2212':'')+fmt(Math.abs(r100(x)));};
      $('.jar-p',j).textContent=pay[i]>0?(v<0?'\u2212':'')+Math.abs(Math.round(v/pay[i]*100))+'%':'';
      var pl=X.plan[X.M[i].ym]||0,inn=X.inflow[X.M[i].ym]||0;
      j.setAttribute('data-tip',X.M[i].name+' '+X.M[i].year+'\nSaved with your changes '+sg(v)+'\nAs things are '+sg(b)+(pl?'\nPlanned expense −'+fmt(pl):'')+(inn?'\nMoney in +'+fmt(inn):''));
    });
  }

  // ---------------------------------------------------------------- savings plan
  function planView(){
    var s=load(),M=months(12);
    var opts=M.map(function(m){return '<option value="'+m.ym+'"'+(m.ym===s.goalYm?' selected':'')+'>'+m.name+' '+m.year+'</option>';}).join('');
    return '<section class="pnl sp" id="fp-plan"><header class="pnl-h"><span class="pnl-t"><i class="pnl-dot"></i>Savings plan</span><span class="pnl-m">what you save, what you could, and your goal</span></header><div class="pnl-b">'+
      '<div class="ol-stats" id="sp-stats"></div>'+
      '<p class="ol-month" id="sp-lead"></p>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Your target</span><small class="ol-hint">blank uses the recommended amount</small></div>'+
        '<div class="sp-goal"><div class="fld" data-out="target"><span class="lbl">Save each month, on base salary</span>'+money(s.target,'','')+'</div></div>'+
        '<div id="sp-flag"></div></div>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Fixed costs in a pay cycle</span><small class="ol-hint">counted every month and never cut</small></div><dl class="sp-fixed" id="sp-fixed"></dl></div>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Where to cut, a month</span><label class="fp-logged" data-out="cutride"><input type="checkbox"'+(s.cutRide?' checked':'')+'> Cut InDrive too</label></div><p class="fc-note sp-order">Shopping is cut most, then surprise buys, then food'+(s.cutRide?' and InDrive':'')+'.</p><ul class="sp-cuts" id="sp-cuts"></ul></div>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Month by month, against your target</span></div><div id="sp-months"></div></div>'+
      '<div class="ol-sub"><div class="ol-subh"><span class="lbl">Your goal</span></div>'+
        '<div class="sp-goal"><div class="fld" data-out="goal"><span class="lbl">Pay myself to reach</span>'+money(s.goal,'','e.g. 500,000')+'</div>'+
        '<div class="fld" data-out="goalm"><span class="lbl">By</span><select class="inline ol-m" aria-label="By">'+(s.goalYm?'':'<option value="" selected>Pick a month</option>')+opts+'</select></div></div>'+
        '<div id="sp-goal-r"></div></div>'+
    '</div></section>';
  }
  /* the savings plan: your target and the monthly budgets it leaves, shared by the plan panel and the outlook chart.
     can[i] is what coming month i saves on those budgets, path[i] where Pay myself gets with it */
  function planModel(S){
    var O=S.O,P=S.P,rows=S.rows,H=rows.length,s=load(),asc=function(a,b){return a-b;};
    // an average month in the outlook: saved out of everything coming in
    var cashIn=rows.reduce(function(a,r){return a+r.salary+r.inflow;},0),saved=rows.reduce(function(a,r){return a+r.saveP50;},0);
    // modest: food, shopping and InDrive at the average of your cheaper half of past months, no surprise buys
    var days=R.hist.reduce(function(a,x){return a+x.len;},0)||1;
    // months with far fewer days logged than usual look under-logged, not modest, so they are left out here
    var cover=R.hist.map(function(x){return Object.keys(x.logged).length/x.len;}),mc=cover.slice().sort(asc)[Math.floor(cover.length/2)];
    var full=R.hist.filter(function(x,i){return cover[i]>=mc*0.6;}),thin=R.hist.length-full.length;
    var cheap=function(f){var a=full.map(function(x){return f(x)/x.len*MDAYS;}).sort(asc),h=Math.max(1,Math.floor(a.length/2));return mean(a.slice(0,h));};
    // with "Cut InDrive too" off it sits with the fixed costs at its likely month; on, it can be cut like food
    var cutRide=!!s.cutRide,CATS=['food','shop','surprise'].concat(cutRide?['ride']:[]),LBL={food:'Food',shop:'Shopping',surprise:'Surprise buys',ride:'InDrive'};
    var now={food:P.parts.food*S.lv,shop:shopMean(S.limit),surprise:S.expSurprise},rideM=P.parts.ride*S.lv;
    var modest={food:Math.min(now.food,cheap(function(x){return x.food;})),shop:Math.min(now.shop,cheap(function(x){return x.shop;})),surprise:0};
    if(cutRide){now.ride=rideM;modest.ride=Math.min(rideM,cheap(function(x){return x.ride;}));}
    var sum=function(o){return CATS.reduce(function(a,k){return a+o[k];},0);};
    var essM=P.parts.ess*S.lv-(O.groomAlt?S.gMonth/2:0),other=essM+(cutRide?0:rideM),fixed=P.mama+P.touheed+P.bills+other,free=O.base-fixed;
    // shopping bends most, surprise buys next, food least: a cut is shared by these weights, each capped at what it has room for
    var W={shop:3,surprise:2,food:1,ride:1};
    var share=function(amount,cap){
      var out={},left=amount,act=CATS.filter(function(k){out[k]=0;return cap[k]>0;});
      while(left>0.5&&act.length){
        var tw=act.reduce(function(a,k){return a+W[k];},0),next=[],used=0;
        act.forEach(function(k){var g=Math.min(cap[k]-out[k],left*W[k]/tw);out[k]+=g;used+=g;if(cap[k]-out[k]>0.5) next.push(k);});
        left-=used;act=next;
      }
      return out;
    };
    var usual=free-sum(now),best=free-sum(modest),rec=Math.floor(best/500)*500;
    var T=s.target>0?s.target:rec;
    /* a month's budget for the target: the cut is shared out by the weights above. "Doable" while the total cut is
       no more than your usual month runs above your cheaper months; deeper than that is flagged */
    var room=free-T,bud={},level;
    if(room<0){CATS.forEach(function(k){bud[k]=0;});level='fixed';}
    else if(room>=sum(now)){CATS.forEach(function(k){bud[k]=now[k];});level='easy';}
    else{
      var cut=sum(now)-room,slack=sum(now)-sum(modest);
      // shopping and surprise buys can go all the way down; food only to your cheaper months, and below that last
      // InDrive, when cut, works like food: down to your cheaper months first, below that last
      var cap1={food:now.food-modest.food,shop:now.shop,surprise:now.surprise,ride:cutRide?now.ride-modest.ride:0},c1=share(cut,cap1),got=sum(c1);
      CATS.forEach(function(k){bud[k]=now[k]-c1[k];});
      // past that, food (and InDrive, when cut) shrink in proportion to what is left of them
      if(cut-got>0.5){var lf=cut-got,base2=bud.food+(cutRide?bud.ride:0)||1,f2=Math.max(0,1-lf/base2);bud.food*=f2;if(cutRide) bud.ride*=f2;}
      level=cut<=slack?'modest':'deep';
    }
    // months with planned money in or a planned expense tighten to modest spending (if the target is not already tighter)
    var spend=sum(bud),mSpend=sum(modest),special=function(ym){return (S.inflow[ym]||0)>0||(S.plan[ym]||0)>0;};
    var can=S.rows.map(function(r,i){var ym=months(12)[i].ym;return r.salary+(S.inflow[ym]||0)-(S.plan[ym]||0)-r.mama-r.touheed-P.bills-other-(special(ym)?Math.min(spend,mSpend):spend);});
    var path=[],bal=r100(S.start.bal);can.forEach(function(c){bal+=c;path.push(bal);});
    return {O:O,P:P,rows:rows,H:H,s:s,asc:asc,cashIn:cashIn,saved:saved,days:days,thin:thin,CATS:CATS,LBL:LBL,now:now,rideM:rideM,modest:modest,sum:sum,essM:essM,other:other,fixed:fixed,free:free,usual:usual,best:best,rec:rec,T:T,room:room,bud:bud,level:level,cutRide:cutRide,spend:spend,mSpend:mSpend,special:special,can:can,path:path};
  }

  function drawPlan(I,C,S){
    var box=$('#fp-plan');if(!box) return;
    var Q=planModel(S),O=Q.O,P=Q.P,rows=Q.rows,H=Q.H,s=Q.s,asc=Q.asc,cashIn=Q.cashIn,saved=Q.saved,days=Q.days,thin=Q.thin,CATS=Q.CATS,LBL=Q.LBL,now=Q.now,rideM=Q.rideM,modest=Q.modest,sum=Q.sum,essM=Q.essM,other=Q.other,fixed=Q.fixed,free=Q.free,usual=Q.usual,best=Q.best,rec=Q.rec,T=Q.T,room=Q.room,bud=Q.bud,level=Q.level;
    var pc=function(v,of){return of>0?Math.round(v/of*100)+'%':'–';};
    var tile=function(k,v,sub,cls){return '<div><span>'+esc(k)+'</span><b class="'+(cls||'')+'">'+v+'</b><small>'+sub+'</small></div>';};
    $('#sp-stats').innerHTML=
      tile('You save, an average month',esc(pc(saved/H,cashIn/H)),'about '+esc(fmt(r100(saved/H)))+' of '+esc(fmt(r100(cashIn/H)))+' coming in, over the next '+H+' months',saved<0?'neg':'')+
      tile('Recommended, going modest',esc(fmt(rec)),pc(rec,O.base)+' of your '+esc(fmt(O.base))+' base salary, '+esc(fmtS(r100(best-usual)))+' on your usual month')+
      tile('Your target',esc(fmt(T)),(s.target>0?'set by you':'the recommended amount')+' · '+pc(T,O.base)+' of base',level==='fixed'?'neg':'');
    var tin=$('[data-out="target"] input',box);if(tin) tin.placeholder=fmt(rec).replace(/^Rs\s*/,'');
    $('#sp-lead').innerHTML='Going modest means food and shopping at what your cheaper half of past months cost, no surprise buys, and InDrive at its likely figure. You have done it before, so it is realistic'+(thin?' ('+thin+' month'+(thin===1?'':'s')+' with few days logged left out)':'')+': base '+esc(fmt(O.base))+
      ' − fixed costs '+esc(fmt(r100(fixed)))+' − food '+esc(fmt(r100(modest.food)))+' − shopping '+esc(fmt(r100(modest.shop)))+' = <b>'+esc(fmt(r100(best)))+'</b>.';
    // how the target sits against your costs
    var fl={fixed:['critical','Runs into your fixed costs','After your fixed costs ('+fmt(r100(fixed))+', listed below), your base leaves '+fmt(r100(free))+'. Saving '+fmt(T)+' is '+fmt(r100(-room))+' more than that, with nothing left for food. The most you could save, eating nothing, is '+fmt(r100(free))+'; going modest it is '+fmt(rec)+'.'],
      deep:['warning','Deeper than your cheaper months','Saving '+fmt(T)+' leaves '+fmt(r100(room))+' a month for food, shopping'+(Q.cutRide?', InDrive':'')+' and surprise buys, '+fmt(r100(T-best))+' below your cheaper months. Food would be '+fmt(r100(bud.food))+' a month, against '+fmt(r100(modest.food))+' in your cheaper months.'],
      modest:['good','Doable','Saving '+fmt(T)+' needs '+fmt(r100(T-usual))+' a month less than your usual, no more than going modest saves. Shopping '+fmt(r100(bud.shop))+', surprise buys '+fmt(r100(bud.surprise))+(Q.cutRide?', InDrive '+fmt(r100(bud.ride)):'')+', food '+fmt(r100(bud.food))+' a month.'],
      easy:['good','Your usual month already does this','Your usual month saves about '+fmt(r100(usual))+', '+fmt(r100(usual-T))+' more than your target, without cutting anything.']}[level];
    $('#sp-flag').innerHTML='<div class="sp-flag '+fl[0]+'"><b>'+esc(fl[1])+'</b><p>'+esc(fl[2])+'</p></div>';
    // every fixed cost a month, one by one
    var k1=MDAYS/R.days,fx=[['Groceries (to Mama)',P.mama],['Transport (to Touheed)',P.touheed]]
      .concat(R.bills.filter(function(b){return b.amt>0;}).map(function(b){return [b.label||'Bill',b.amt];}))
      .concat([['Laundry',O.ess.laundry*S.lv],['Toiletries'+(O.groomAlt?' (every other month, averaged)':''),O.ess.groom*S.lv/(O.groomAlt?2:1)]].filter(function(x){return x[1]>0;}))
      .concat(Q.cutRide?[]:[['InDrive (likely a month)',rideM]]);
    $('#sp-fixed').innerHTML=fx.map(function(x){return '<div><dt>'+esc(x[0])+'</dt><dd>'+esc(fmt(r100(x[1])))+'</dd></div>';}).join('')+
      '<div class="tot"><dt>Fixed costs a month</dt><dd>'+esc(fmt(r100(fixed)))+'</dd></div>';
    // where the difference is, biggest first, with what drives it
    var top=function(key){
      var m={};R.hist.forEach(function(x){Object.keys(x[key]).forEach(function(k){var e=x[key][k],t=m[k]||(m[k]={name:e.name,amt:0,n:0});t.amt+=e.amt;t.n+=e.n;});});
      return Object.keys(m).map(function(k){return m[k];}).sort(function(a,b){return b.amt-a.amt;}).slice(0,3)
        .map(function(e){var per=MDAYS/days;return esc(e.name)+' '+esc(fmt(r100(e.amt*per)))+' ('+Math.max(1,Math.round(e.n*per))+'×)';}).join(', ');
    };
    var lumps=[];R.hist.forEach(function(x){lumps=lumps.concat(x.lumps);});
    var why={
      food:'Biggest each month: '+top('fi')+'.',
      shop:(top('si')?'Biggest each month: '+top('si')+'. ':'')+(now.shop-bud.shop>=100?'Set your shopping limit in the outlook to '+fmt(Math.ceil(bud.shop/1000)*1000)+' to plan for it.':'Your shopping limit already fits.'),
      ride:'About '+(R.hist.reduce(function(a,x){return a+x.rides;},0)*MDAYS/days).toFixed(0)+' rides a month, likely '+fmt(r100(rideM))+' a month; your cheaper months came to '+fmt(r100(modest.ride||0))+'. Fewer one-off trips, and Touheed for office days, brings it down.',
      surprise:lumps.length?lumps.length+' one-off buys of Rs 10,000+ in your last '+R.hist.length+' months, the biggest '+fmt(Math.max.apply(null,lumps))+'. Wait a month before any big buy, or plan it as a planned expense.':'Keep big one-off buys planned rather than sudden.'};
    $('#sp-cuts').innerHTML=CATS.map(function(k){return {k:k,cut:Math.max(0,now[k]-bud[k])};}).sort(function(a,b){return b.cut-a.cut;}).map(function(c){
      var k=c.k,under=bud[k]<modest[k]-50;
      return '<li><div class="sp-h"><b>'+LBL[k]+'</b><span>'+esc(fmt(r100(now[k])))+' → '+esc(fmt(r100(bud[k])))+(under?' <i class="sp-deep">below your cheaper months</i>':'')+'</span><em class="'+(c.cut>=100?'':'sp-0')+'">'+(c.cut>=100?'save '+esc(fmt(r100(c.cut))):'no cut needed')+'</em></div><p>'+why[k]+'</p></li>';
    }).join('');
    // each coming month on these budgets: base months save the target; pay, advances, planned expenses and money in move it
    var spend=Q.spend,Mo=months(12).slice(0,H);
    var mon=Mo.map(function(m,i){
      var r=rows[i],plan=S.plan[m.ym]||0,inn=S.inflow[m.ym]||0;
      var can=Q.can[i];
      var why2=[];
      if(r.salary!==O.base) why2.push('pay '+fmt(r.salary)+' ('+(r.salary>O.base?'+':'−')+fmt(Math.abs(r.salary-O.base))+' on base)');
      if(r.mama+r.touheed<P.mama+P.touheed) why2.push('advance already paid '+fmtS(P.mama+P.touheed-r.mama-r.touheed));
      if(inn) why2.push('money in +'+fmt(inn));
      if(plan) why2.push('planned −'+fmt(plan));
      return {m:m,can:can,d:can-T,why:why2,plan:plan,inn:inn};
    });
    var row=function(x){var d=r100(x.d);return '<tr class="'+(d<0?'sp-under':d>0?'sp-over':'')+'"><td>'+esc(x.m.name+' '+x.m.year)+'</td><td>'+esc(x.why.join(' · ')||'base month')+'</td><td class="n">'+esc(fmtS(r100(x.can)))+'</td><td class="n">'+(Math.abs(d)<100?'on target':(d>0?'+':'')+esc(fmtS(d)))+'</td></tr>';};
    // months on base salary with nothing planned save the target exactly, so only the others are listed
    var diff=mon.filter(function(x){return x.why.length;});
    var nx=mon[0],short=mon.filter(function(x){return x.d<=-100&&x.plan;}),boost=mon.filter(function(x){return x.inn;});
    var notes=[];
    if(level!=='fixed'){
      notes.push('<b>Next month ('+esc(nx.m.name)+')</b>: '+(Math.abs(nx.d)<100?'you can save about your target, '+esc(fmt(r100(nx.can)))+'.':'you can save about <b>'+esc(fmt(r100(nx.can)))+'</b>, '+esc(fmt(r100(Math.abs(nx.d))))+(nx.d>0?' more':' less')+' than your target'+(nx.why.length?', from '+esc(nx.why.join(', ')):'')+'.'));
      notes.push(short.length?'<b>Below target because of planned expenses</b>: '+short.map(function(x){return esc(x.m.name)+' (can save '+esc(fmt(r100(Math.max(0,x.can))))+(x.can<0?', '+esc(fmt(r100(-x.can)))+' from Pay myself':'')+')';}).join(', ')+'.':'<b>No month falls below target</b> because of planned expenses.');
      if(boost.length) notes.push('<b>Money in</b>: '+boost.map(function(x){return esc(x.m.name)+' saves '+esc(fmt(r100(x.d)))+' more (all '+esc(fmt(x.inn))+' of the money in'+(x.d-x.inn>=100?', and spending modestly that month':'')+(x.plan?', after its planned expense':'')+')';}).join(', ')+'.');
      notes.push('Months with money in or a planned expense spend modestly (food and shopping at your cheaper months, no surprise buys) to save as much as they can.');
    }
    $('#sp-months').innerHTML='<ul class="sp-notes">'+notes.map(function(n){return '<li>'+n+'</li>';}).join('')+'</ul>'+
      (diff.length?'<div class="tbl-w"><table class="tbl sp-tbl"><thead><tr><th>Cycle</th><th>What changes</th><th class="n">Can save</th><th class="n">vs target</th></tr></thead><tbody>'+diff.map(row).join('')+'</tbody></table></div>':'')+
      '<p class="fc-note">'+(diff.length?'Every other month is on base salary and saves your target.':'Every coming month is on base salary and saves your target.')+'</p>';
    // the goal: where Pay myself gets by that month on your target's budgets, and at your usual pace
    var out=$('#sp-goal-r'),M=months(12),j=M.map(function(m){return m.ym;}).indexOf(s.goalYm);
    if(!(s.goal>0)||j<0){out.innerHTML='<p class="fc-note">Enter how much you want in Pay myself and by when, and this shows how close your target gets you.</p>';return;}
    var mo=r100(S.start.bal),us=mo;
    for(var i=0;i<=j;i++){
      var sal=(i===0&&O.next!=null?O.next:O.base)+(S.inflow[M[i].ym]||0)-(S.plan[M[i].ym]||0);
      var pay=i===0?rows[0].mama+rows[0].touheed:P.mama+P.touheed,b=sal-pay-P.bills-other;
      mo+=b-(Q.special(M[i].ym)?Math.min(spend,Q.mSpend):spend);us+=b-sum(now);
    }
    var n=j+1,need=(s.goal-S.start.bal)/n,gap=mo-s.goal;
    var sc=Math.max(s.goal,mo,us)*1.04,pct=Math.max(0,mo/sc*100),pu=Math.max(0,us/sc*100),pg=s.goal/sc*100;
    var when=M[j].name+' '+M[j].year;
    out.innerHTML='<div class="sp-bar" role="img" aria-label="Your target reaches '+Math.round(mo/s.goal*100)+'% of your goal"><i class="sp-mo" style="width:'+pct.toFixed(1)+'%"></i><i class="sp-us" style="width:'+pu.toFixed(1)+'%"></i><b class="sp-gl" style="left:'+pg.toFixed(1)+'%"></b></div>'+
      '<div class="legend sm"><span><i class="sw c3"></i>On your target '+esc(fmt(r100(mo)))+'</span><span><i class="sw cn"></i>Usual pace '+esc(fmt(r100(us)))+'</span><span><i class="sw sp-glsw"></i>Goal '+esc(fmt(s.goal))+'</span></div>'+
      '<p class="sp-verdict '+(gap>=0?'good':'short')+'">'+(gap>=0
        ?'On your target, Pay myself reaches about <b>'+esc(fmt(r100(mo)))+'</b> by '+esc(when)+': your goal, with <b>'+esc(fmt(r100(gap)))+'</b> to spare.'+(us>=s.goal?' Even your usual pace gets there.':' At your usual pace you would reach '+esc(fmt(r100(us)))+', '+esc(fmt(r100(s.goal-us)))+' short.')
        :'On your target, Pay myself reaches about <b>'+esc(fmt(r100(mo)))+'</b> by '+esc(when)+', <b>'+Math.round(mo/s.goal*100)+'%</b> of your goal and '+esc(fmt(r100(-gap)))+' short.')+
      '</p>'+goalPlan(Q,S,M,j);
  }
  /* how to reach the goal: months with planned money in save as much as they can (all the money in, plus spending
     modestly that month), and what is still needed is spread over the other months. On a base month that is one
     amount; months with other pay, an advance or a planned expense save that amount plus or minus the difference. */
  function goalPlan(Q,S,M,j){
    var s=load(),O=Q.O,P=Q.P,need=s.goal-S.start.bal,modestSpend=Q.sum(Q.modest);
    if(need<=0) return '<p class="sp-verdict good">Pay myself is already at '+esc(fmt(r100(S.start.bal)))+', past your goal.</p>';
    var mons=M.slice(0,j+1).map(function(m,i){
      var sal=i===0&&O.next!=null?O.next:O.base,plan=S.plan[m.ym]||0,inn=S.inflow[m.ym]||0;
      var pay=i===0?S.rows[0].mama+S.rows[0].touheed:P.mama+P.touheed;
      // what the month has before food, shopping and surprise buys, against a base month
      var avail=sal-plan-pay-P.bills-Q.other,delta=avail-Q.free,why=[];
      if(sal!==O.base) why.push('pay '+fmt(sal));
      if(pay<P.mama+P.touheed) why.push('advance already paid');
      if(plan) why.push('planned −'+fmt(plan));
      return {m:m,inn:inn,avail:avail,delta:delta,why:why,max:avail+inn-modestSpend};
    });
    var labels={};O.planned.forEach(function(p){if(p.amt>0) (labels[p.ym]=labels[p.ym]||[]).push(p.label||'planned');});
    mons.forEach(function(x){x.plan=S.plan[x.m.ym]||0;});
    // months with money in or a planned expense save the most they can; the rest is spread over the other months
    var spM=mons.filter(function(x){return x.inn>0||x.plan>0;}),reg=mons.filter(function(x){return !(x.inn>0||x.plan>0);});
    var fromSp=spM.reduce(function(a,x){return a+x.max;},0),rest=need-fromSp,dReg=reg.reduce(function(a,x){return a+x.delta;},0);
    var Y=reg.length?(rest-dReg)/reg.length:0,deep=reg.length&&Y>Q.best;
    // if the other months must cut deeper than modest, these months cut just as deep, so everyone shares it evenly
    if(deep) Y=(need-spM.reduce(function(a,x){return a+x.inn+x.delta;},0)-dReg)/mons.length;
    var Yr=Math.ceil(Y/500)*500,when=M[j].name+' '+M[j].year;
    if(deep) spM.forEach(function(x){x.max=x.inn+Yr+x.delta;});
    var how=deep?'on the same tight budget as the other months':'spending modestly (food '+fmt(r100(Q.modest.food))+', shopping '+fmt(r100(Q.modest.shop))+', no surprise buys)';
    var h='<div class="sp-how"><div class="sp-howh">How to get there</div>'+
      '<p>You need <b>'+esc(fmt(r100(need)))+'</b> more in Pay myself by '+esc(when)+', over '+mons.length+' month'+(mons.length===1?'':'s')+'.</p><ul class="sp-notes">';
    spM.forEach(function(x){
      var what=[];if(x.inn) what.push('money in +'+fmt(x.inn));if(x.plan) what.push('planned −'+fmt(x.plan)+(labels[x.m.ym]?' ('+labels[x.m.ym].join(', ')+')':''));
      var v=r100(x.max);
      h+='<li><b>'+esc(x.m.name+' '+x.m.year)+'</b>, '+esc(what.join(', '))+': '+(v>=0
        ?'save <b>'+esc(fmt(v))+'</b>'+(x.plan&&!x.inn&&!deep?' at most, ':', ')+esc(how)+(x.inn?', with all of the money in going into Pay myself':'')+'.'
        :'even '+esc(how)+', <b class="sp-warning">'+esc(fmt(-v))+'</b> comes out of Pay myself that month.')+'</li>';
    });
    if(!deep&&spM.some(function(x){return x.plan>0;})&&reg.length&&Y>0) h+='<li>What the planned-expense month'+(spM.filter(function(x){return x.plan>0;}).length===1?'':'s')+' cannot save is made up by the other months below.</li>';
    if(!reg.length) h+=rest<=0?'<li>That alone reaches your goal.</li>':'<li>Even saving the most in every month leaves you '+esc(fmt(r100(rest)))+' short. Pick a later month.</li>';
    else if(Y<=0) h+='<li>'+(spM.length?'With that, the other months':'The months ahead')+' reach your goal without saving anything extra. Any saving on top is ahead of plan.</li>';
    else{
      var lv=Y>Q.free?['critical','more than your base leaves after fixed costs ('+fmt(r100(Q.free))+'), so not possible']:Y>Q.best?['warning','deeper than your cheaper months (going modest saves '+fmt(Q.rec)+')']:Y>Q.usual?['good','doable going modest']:['good','your usual month already saves this'];
      h+='<li><b>Every other month</b>: save <b class="sp-'+lv[0]+'">'+esc(fmt(Yr))+'</b> on base salary, '+esc(lv[1])+'.'+
        (reg.some(function(x){return Math.abs(x.delta)>=100;})?' Adjusted months: '+reg.filter(function(x){return Math.abs(x.delta)>=100;}).map(function(x){var v=Yr+x.delta;return esc(x.m.name)+' '+(v<0?esc(fmt(r100(-v)))+' out of Pay myself':esc(fmt(r100(v))))+' ('+esc(x.why.join(', '))+')';}).join(', ')+'.':'')+'</li>';
      if(deep){
        // the most you can realistically reach: every month going modest
        var reach=S.start.bal+mons.reduce(function(a,x){return a+x.inn+Q.best+x.delta;},0);
        h+='<li>Staying within your cheaper months every month gets you about <b>'+esc(fmt(r100(reach)))+'</b> by '+esc(when)+', '+esc(fmt(r100(s.goal-reach)))+' short; the rest needs the deeper cuts above. A later month or more money in would avoid them.</li>';
      }
    }
    h+='</ul>';
    if(reg.length&&Y>0&&Y<=Q.free&&Yr!==Q.T) h+='<button type="button" class="btn sm" data-set-target="'+Yr+'">Use '+esc(fmt(Yr))+' as my target</button>';
    return h+'</div>';
  }

  // the outlook chart can open full screen (most useful on a phone, turned sideways)
  var olFS=false;
  function setOlFS(on){
    olFS=on;var w=$('#ol-fsw');if(!w) return;
    w.classList.toggle('on',on);w.setAttribute('role',on?'dialog':'group');
    document.documentElement.classList.toggle('ol-fs-open',on);
    if(UIref) UIref.hideTip();
    var I=inputs(R);drawOutlook(I,compute(R,I));
    var b=$(on?'[data-olfs="0"]':'[data-olfs="1"]');if(b) b.focus();
  }
  var olResize=null;
  window.addEventListener('resize',function(){if(!olFS) return;clearTimeout(olResize);olResize=setTimeout(function(){var I=inputs(R);drawOutlook(I,compute(R,I));},120);});

  var UIref=null;
  function drawOutlook(I,C){
    var box=$('#ol-chart');if(!box) return;
    var S=simulate(I,C),O=S.O,P=S.P,B=S.band,rows=S.rows,H=rows.length,last=B[H-1],PL=planModel(S);
    var monthly=S.planMonthly;
    // the typical month, from where the most likely line goes (planned expenses and money in left out)
    var gain=(last.p50-S.start.bal+rows.reduce(function(a,r){return a+r.planned-r.inflow;},0)-(rows[0].salary-O.base))/H;
    var inTot=rows.reduce(function(a,r){return a+r.inflow;},0);
    $('#ol-innote').innerHTML=inTot?'Expected in <b>'+esc(fmt(inTot))+'</b> over '+H+' months':'';
    var tile=function(k,v,sub,cls){return '<div><span>'+esc(k)+'</span><b class="'+(cls||'')+'">'+v+'</b><small>'+sub+'</small></div>';};
    $('#ol-stats').innerHTML=
      tile('Pay myself by '+rows[H-1].m.name+' '+rows[H-1].m.year,esc(fmt(r100(last.p50))),'likely, from '+esc(fmt(r100(S.start.bal)))+' now')+
      tile('Saved a month, likely',esc(fmtS(r100(gain))),'plan alone: '+esc(fmtS(r100(monthly)))+(O.lumps&&S.lam>0?', before surprise buys':''),gain<0?'neg':'')+
      tile('Likely range',esc(K(last.p10))+' – '+esc(K(last.p90)),'8 in 10 futures land here');
    $('#ol-month').innerHTML='Each month: salary '+esc(fmt(O.base))+' − Mama '+esc(fmt(P.mama))+' − Touheed '+esc(fmt(P.touheed))+' − bills '+esc(fmt(P.bills))+
      ' − food '+esc(fmt(r100(P.parts.food*S.lv)))+' ('+P.foodSrc+') − shopping up to '+esc(fmt(S.limit))+' (it varies month to month, see the table) − essentials '+esc(fmt(r100(P.parts.ess*S.lv)))+' − InDrive '+esc(fmt(r100(P.parts.ride*S.lv)))+
      ' = <b>'+esc(fmtS(r100(monthly+0)))+'</b> saved'+(S.start.dip<0?'. This month’s shortfall of about '+esc(fmt(r100(-S.start.dip)))+' comes out first.':'.');
    var sh=$('#ol-shop-hint');if(sh) sh.textContent=(O.shopLimit==null?'Using your usual, '+fmt(S.limit)+'. ':'')+'Most months land at '+K(S.limit*0.4)+'\u2013'+K(S.limit)+', now and then a little over.';
    $('#ol-lumpnote').textContent=!O.lumps||!(S.lam>0)?'':S.lumpLim!=null?'A surprise month about '+Math.round(S.pSurprise*10)+' in 10 months, up to '+K(S.lumpLim)+' each':'Surprise buys of Rs 10,000+: about '+(Math.round(S.lam*10)/10)+' a month, '+K(S.lumpAvg)+' each (from your history)';
    // chart: recorded Pay myself for past cycles, then the projection from this cycle on
    var past=R.past,A=past.length,isCur=A>0&&past[A-1].day===R.cur.start,s0=isCur?A-1:A,N=s0+H;
    // full screen: as tall as the space the overlay leaves for it
    var W=Math.max(280,box.clientWidth),Hh=olFS?Math.max(240,Math.round(box.clientHeight)):W<520?220:260,pl=46,pr=14,pt=14,pb=28,iw=W-pl-pr,ih=Hh-pt-pb;
    var vals=past.map(function(p){return p.saved;}).concat([S.start.bal]);
    var lo=Math.min(0,Math.min.apply(null,vals.concat(B.map(function(b){return b.p10;}),PL.path))),hi=Math.max.apply(null,vals.concat(B.map(function(b){return Math.max(b.p90,b.p50);}),PL.path));
    // a tight top: of the round steps (1, 2, 2.5 or 5 × 10ⁿ) giving 3 to 9 gridlines, the one whose top sits closest above the highest value
    var span=Math.max(1,hi-Math.min(0,lo)),mag=Math.pow(10,Math.floor(Math.log10(span/9))),best=null;
    [1,2,2.5,5,10,20,25,50].forEach(function(f){
      var st=f*mag,tp=Math.ceil(hi*1.005/st)*st,bt=lo<0?-Math.ceil(-lo*1.05/st)*st:0,n=Math.round((tp-bt)/st);
      if(n>=3&&n<=Math.max(3,Math.min(9,Math.floor(ih/22)))&&(!best||tp-bt<best.top-best.bot)) best={step:st,top:tp,bot:bt};
    });
    var step=best.step,top=best.top,bot=best.bot;
    var X=function(i){return pl+iw*i/Math.max(1,N);},Y=function(v){return pt+ih*(1-(v-bot)/(top-bot));};
    var g='',ticks=Math.round((top-bot)/step);
    for(var t=0;t<=ticks;t++){var v=bot+(top-bot)*t/ticks;g+='<line class="ol-grid'+(Math.abs(v)<1e-6?' zero':'')+'" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+Y(v).toFixed(1)+'" y2="'+Y(v).toFixed(1)+'"/><text class="ol-ax" x="'+(pl-6)+'" y="'+(Y(v)+3.5).toFixed(1)+'" text-anchor="end">'+esc(K(v))+'</text>';}
    if(bot<0) g+='<line class="ol-grid zero" x1="'+pl+'" x2="'+(W-pr)+'" y1="'+Y(0).toFixed(1)+'" y2="'+Y(0).toFixed(1)+'"/>';
    // a divider where the record ends and the projection begins
    g+='<line class="ol-now" x1="'+X(s0).toFixed(1)+'" x2="'+X(s0).toFixed(1)+'" y1="'+pt+'" y2="'+(pt+ih)+'"/><text class="ol-ax ol-nowt" x="'+(X(s0)+5).toFixed(1)+'" y="'+(pt+9)+'">PROJECTED →</text>';
    var pts=[{x:X(s0),p10:S.start.bal,p90:S.start.bal,p50:S.start.bal}].concat(B.map(function(b,i){return {x:X(s0+i+1),p10:b.p10,p90:b.p90,p50:b.p50};}));
    var band='M'+pts.map(function(p){return p.x.toFixed(1)+','+Y(p.p90).toFixed(1);}).join('L')+'L'+pts.slice().reverse().map(function(p){return p.x.toFixed(1)+','+Y(p.p10).toFixed(1);}).join('L')+'Z';
    var line='M'+pts.map(function(p){return p.x.toFixed(1)+','+Y(p.p50).toFixed(1);}).join('L');
    // your savings plan: the target's budgets each month, from the same starting point
    var pline='M'+X(s0).toFixed(1)+','+Y(S.start.bal).toFixed(1)+PL.path.map(function(v,i){return 'L'+X(s0+i+1).toFixed(1)+','+Y(v).toFixed(1);}).join('');
    var act=A?'<path class="ol-act" d="M'+past.map(function(p,i){return X(i).toFixed(1)+','+Y(p.saved).toFixed(1);}).join('L')+'"/>'+
      past.map(function(p,i){return '<circle class="ol-actdot" cx="'+X(i).toFixed(1)+'" cy="'+Y(p.saved).toFixed(1)+'" r="4"/>';}).join(''):'';
    // this cycle's shortfall: from the recorded figure down to where the projection starts
    var drop=isCur&&Math.abs(past[A-1].saved-S.start.bal)>=1?'<line class="ol-drop" x1="'+X(s0).toFixed(1)+'" x2="'+X(s0).toFixed(1)+'" y1="'+Y(past[A-1].saved).toFixed(1)+'" y2="'+Y(S.start.bal).toFixed(1)+'"/>':'';
    var labs=past.map(function(p){return p.label;}).concat(isCur?[]:['Now']).concat(rows.map(function(r){return r.m.name+(r.m.name==='Jan'?' ’'+String(r.m.year).slice(2):'');}));
    // as many month labels as fit, always keeping the last one
    var step=Math.max(1,Math.ceil(N*48/iw)),xl='';
    labs.forEach(function(lab,i){if(i!==N&&(i%step||N-i<step)) return;xl+='<text class="ol-ax'+(i===s0?' ol-cur':'')+'" x="'+X(i).toFixed(1)+'" y="'+(Hh-8)+'" text-anchor="'+(i===0?'start':i===N?'end':'middle')+'">'+esc(lab)+'</text>';});
    var marks=rows.map(function(r,i){var x=X(s0+i+1).toFixed(1),m='';
      if(r.planned) m+='<line class="ol-pl" x1="'+x+'" x2="'+x+'" y1="'+pt+'" y2="'+(pt+ih)+'"/><rect class="ol-plm" x="'+(+x-4)+'" y="'+(pt+ih-4)+'" width="8" height="8" rx="1" transform="rotate(45 '+x+' '+(pt+ih)+')"/>';
      if(r.inflow) m+='<line class="ol-pl ol-inl" x1="'+x+'" x2="'+x+'" y1="'+pt+'" y2="'+(pt+ih)+'"/><circle class="ol-inm" cx="'+x+'" cy="'+(pt+ih-(r.planned?12:0))+'" r="4.5"/>';
      return m;}).join('');
    box.innerHTML='<svg width="'+W+'" height="'+Hh+'" viewBox="0 0 '+W+' '+Hh+'" role="img" aria-label="Recorded and projected Pay myself balance">'+g+marks+
      '<path class="ol-band" d="'+band+'"/>'+act+drop+'<path class="ol-pline" d="'+pline+'"/><path class="ol-line" d="'+line+'"/>'+
      '<circle class="ol-pend" cx="'+X(N).toFixed(1)+'" cy="'+Y(PL.path[H-1]).toFixed(1)+'" r="3.5"/>'+
      '<circle class="ol-dot" cx="'+X(s0).toFixed(1)+'" cy="'+Y(S.start.bal).toFixed(1)+'" r="4"/>'+
      '<circle class="ol-end" cx="'+X(N).toFixed(1)+'" cy="'+Y(last.p50).toFixed(1)+'" r="4"/>'+
      '<line class="ol-cross" id="ol-cross" y1="'+pt+'" y2="'+(pt+ih)+'" hidden/><circle class="ol-hov" id="ol-hov" r="5" hidden/><circle class="ol-hov ol-hovp" id="ol-hovp" r="4.5" hidden/>'+
      xl+'<rect class="ol-hit" x="'+pl+'" y="0" width="'+iw+'" height="'+(pt+ih)+'"/></svg>';
    var hit=$('.ol-hit',box),cross=$('#ol-cross'),hov=$('#ol-hov'),hovp=$('#ol-hovp');
    var move=function(e){
      var rc=box.getBoundingClientRect(),x=e.clientX-rc.left,i=Math.max(0,Math.min(N,Math.round((x-pl)/iw*N)));
      var cx=X(i).toFixed(1),cy,h;
      hovp.setAttribute('hidden','');
      if(i<s0||(i===s0&&isCur)){
        var p=past[i],prev=i>0?past[i-1]:null;cy=Y(p.saved);
        h='<div class="tt-h">'+esc(p.full)+' · recorded</div><div class="tt-b">Pay myself '+esc(fmt(p.saved))+(prev?'<br>'+(p.saved===prev.saved?'no change since '+esc(prev.full):(p.saved>prev.saved?'+':'\u2212')+esc(fmt(Math.abs(p.saved-prev.saved)))+' since '+esc(prev.full)):'')+
          (i===s0?'<br>Likely '+esc(fmt(r100(S.start.bal)))+' by '+esc(fmtDay(R.lastDay))+(S.start.dip<0?' (recommended), after this month’s shortfall':''):'')+'</div>';
      }else if(i===s0){cy=Y(S.start.bal);h='<div class="tt-h">Now</div><div class="tt-b">Pay myself '+esc(fmt(S.start.bal))+'</div>';}
      else{var j=i-s0-1,r=rows[j],b=B[j];cy=Y(b.p50);hovp.setAttribute('cx',cx);hovp.setAttribute('cy',Y(PL.path[j]).toFixed(1));hovp.removeAttribute('hidden');
        // that month's expected spending, item by item (the same plan the forecast uses)
        var k=MDAYS/R.days,f=S.lv,items=[['Groceries (to Mama)',r.mama],['Transport (to Touheed)',r.touheed],['Food',P.parts.food*f]]
          .concat([['Laundry',O.ess.laundry*f],['Toiletries',r.groom]])
          .concat([['InDrive',P.parts.ride*f],['Shopping',r.shop],['Bills and subscriptions',r.bills]]).concat(r.planned?[['Planned expense',r.planned]]:[]);
        var tot=items.reduce(function(a2,x){return a2+x[1];},0);
        h='<div class="tt-h">'+esc(r.m.name+' '+r.m.year)+' cycle</div><div class="tt-b">Pay myself likely '+esc(fmt(r100(b.p50)))+' <span class="tt-r">('+esc(K(b.p10))+'\u2013'+esc(K(b.p90))+')</span>'+
          '<br><span class="tt-pl">On your plan '+esc(fmt(r100(PL.path[j])))+' (saving '+esc(fmtS(r100(PL.can[j])))+', target '+esc(fmt(PL.T))+')</span>'+
          // built on the month before: this cycle's actual Pay myself for the first month, the likely one after that
          '<br>= '+(j?esc(rows[j-1].m.name)+' likely '+esc(fmt(r100(B[j-1].p50))):esc(R.cur.name)+(S.start.dip<0?' likely (recommended) ':' actual ')+esc(fmt(r100(S.start.bal))))+' + saved '+esc(fmtS(r.saveP50))+'<br>Salary '+esc(fmt(r.salary))+(r.inflow?' + money in '+esc(fmt(r.inflow)):'')+'</div>'+
          '<dl class="tt-g">'+items.filter(function(x){return x[1]>0;}).map(function(x){return '<dt>'+esc(x[0])+'</dt><dd>'+esc(fmt(r100(x[1])))+'</dd>';}).join('')+
          (r.surprise?'<dt>'+(r.surprise>0?'Ups and downs, surprise buys':'Ups and downs, under plan')+(S.lumpLim!=null?' (limit '+esc(K(S.lumpLim))+')':'')+'</dt><dd>'+esc(fmtS(r.surprise))+'</dd>':'')+
          '<dt class="tt-t">Expenses</dt><dd class="tt-t">'+esc(fmt(r100(r.salary+r.inflow-r.saveP50)))+'</dd><dt class="tt-t">Saved about</dt><dd class="tt-t">'+esc(fmtS(r100(r.saveP50)))+'</dd></dl>';}
      cross.setAttribute('x1',cx);cross.setAttribute('x2',cx);cross.removeAttribute('hidden');
      hov.setAttribute('cx',cx);hov.setAttribute('cy',cy.toFixed(1));hov.removeAttribute('hidden');
      if(UIref) UIref.showTip(h,e.clientX,e.clientY);
    };
    hit.addEventListener('pointermove',move);hit.addEventListener('pointerdown',move);
    hit.addEventListener('pointerleave',function(){cross.setAttribute('hidden','');hov.setAttribute('hidden','');hovp.setAttribute('hidden','');if(UIref) UIref.hideTip();});
    // what the record says, next to what the projection says
    if(A>1){
      var f=past[0],l=past[A-1],per=(l.saved-f.saved)/(A-1);
      $('#ol-hist').innerHTML='Recorded: Pay myself went from <b>'+esc(fmt(f.saved))+'</b> in '+esc(f.full)+' to <b>'+esc(fmt(l.saved))+'</b> in '+esc(l.full)+', about <b>'+esc(fmtS(r100(per)))+'</b> a month. The projection expects about <b>'+esc(fmtS(r100(gain)))+'</b> a month from here.';
    }else $('#ol-hist').textContent='';
    // month by month
    $('#ol-table').innerHTML='<thead><tr><th>Cycle</th><th class="n">Salary</th><th class="n">Mama + Touheed</th><th class="n">Bills</th><th class="n">Spending</th><th class="n">Shopping</th><th class="n">Planned</th><th class="n">Money in</th><th class="n">Saved (likely)</th><th class="n">Pay myself</th></tr></thead><tbody>'+
      R.past.filter(function(p){return p.day!==R.cur.start;}).map(function(p){return '<tr class="ol-rec"><td>'+esc(p.full)+' <small>recorded</small></td><td class="n" colspan="8"></td><td class="n">'+esc(fmt(p.saved))+'</td></tr>';}).join('')+
      // this cycle: the actual Pay myself the first projected month builds on
      '<tr class="ol-rec ol-now-row"><td>'+esc(R.cur.name)+' <small>'+(S.start.dip<0?'now, recommended (actual '+esc(fmt(R.saved))+', less the shortfall)':'now, actual')+'</small></td><td class="n" colspan="8"></td><td class="n">'+esc(fmt(S.start.bal))+'</td></tr>'+
      rows.map(function(r,i){return '<tr><td>'+esc(r.m.name+' '+r.m.year)+'</td><td class="n">'+esc(fmt(r.salary))+'</td><td class="n">'+esc(fmt(r.mama+r.touheed))+'</td><td class="n">'+esc(fmt(r.bills))+'</td><td class="n">'+esc(fmt(r100(r.spend)))+'</td><td class="n'+(r.shop>S.limit?' ol-over':'')+'">'+esc(fmt(r.shop))+'</td><td class="n">'+(r.planned?esc(fmt(r.planned)):'–')+'</td><td class="n">'+(r.inflow?'+'+esc(fmt(r.inflow)):'–')+'</td><td class="n">'+esc(fmtS(r100(r.saveP50)))+'</td><td class="n">'+esc(fmt(r100(B[i].p50)))+'</td></tr>';}).join('')+'</tbody>';
    drawPlan(I,C,S);
    drawLab(S);
  }

  // a bill's estimate for a cycle, shared with the Overview
  function billAmt(cycleStart,key){var o=(load().bills[String(cycleStart)]||{})[key];return o&&o.amt!=null?o.amt:null;}
  function setBillAmt(cycleStart,key,v){var s=load(),b=s.bills[String(cycleStart)]=s.bills[String(cycleStart)]||{};b[key]=b[key]||{};b[key].amt=v;save();}

  function fee(key){var s=load();return s.fees[key]!=null?s.fees[key]:(PEOPLE.filter(function(p){return p.key===key;})[0]||{}).fee||0;}
  function setFee(key,v){var s=load();s.fees[key]=v;save();}

  return {billAmt:billAmt,setBillAmt:setBillAmt,fee:fee,setFee:setFee,view:view,draw:draw,flow:cfView,drawFlow:drawCf,_model:model,_compute:compute,_inputs:inputs};
})();
