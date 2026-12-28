/* Insights: what goes where month by month, who holds your money, what habits cost in a year, rows to tidy.
   The sums come from Brain (brain.js); the money in, out and saved chart is drawn by forecast.js. */
var Insights=(function(){
  var L=window.Ledger,esc=L.esc,fmt=L.fmt,K=Viz.kfmt,MON=Logic.MON;
  var MONTHS=['January','February','March','April','May','June','July','August','September','October','November','December'];
  var KEY='ledger.insights.v1',M=null,ui=null,st=null;
  function $(s,r){return (r||document).querySelector(s);}
  function $$(s,r){return Array.prototype.slice.call((r||document).querySelectorAll(s));}
  function load(){
    if(st) return st;
    try{st=JSON.parse(localStorage.getItem(KEY)||'null');}catch(e){}
    if(!st||typeof st!=='object') st={};
    st.settled=st.settled||{};st.skip=st.skip||{};st.tab=st.tab||{};
    return st;
  }
  function save(){try{localStorage.setItem(KEY,JSON.stringify(st));}catch(e){}}
  function dm(n){var d=Brain.ymd(n);return d.d+' '+MON[d.m];}
  function r10(n){return Math.round(n/10)*10;}
  function r100(n){return Math.round(n/100)*100;}
  function neg(n){return (n<0?'\u2212':'')+fmt(Math.abs(n));}
  function toast(m,a){if(window.LedgerEditor) LedgerEditor.toast(m,a);}
  function plural(n,w){return n+' '+w+(n===1?'':'s');}

  /* How long the money lasts at the usual pace, for the Overview's signal: what is free once the bills still due
     are set aside, on the budget the Forecast tab keeps (same Remaining, same ticked bills, same payday). */
  function budget(m){
    M=m;M.cs=Logic.subscriptions(M.cyc,M.cyc.length-1);
    var R=Forecast._model(M);
    if(R.msg) return {msg:R.msg};
    var C=Forecast._compute(R,Object.assign({},Forecast._inputs(R),{mode:'food'}),true);
    var spentToday=Brain.sum(R.cur.tx.filter(function(t){return t.day===M.today&&Brain.everyday(t);}),function(t){return t.amt;});
    var late=Brain.lateDaily(M.cyc,M.today-R.cur.start,4);
    // the last day the money covers at that everyday pace, today included
    return {R:R,out:late&&late.day>0?M.today+Math.max(0,Math.floor((C.base+spentToday)/late.day)):null};
  }

  // stacked columns: items [{label, tip, parts: [value…]}], classes per part
  // with key, each column is a button that picks its month
  function stack(items,cl,h,key,sel){
    var mx=Math.max.apply(null,items.map(function(i){return Brain.sum(i.parts,function(v){return Math.max(0,v);});}).concat([1]));
    return '<div class="stk'+(items.length>8?' many':'')+'" style="height:'+(h||150)+'px">'+items.map(function(i){
      var t=Brain.sum(i.parts,function(v){return Math.max(0,v);});
      var tag=key?'button':'div';
      return '<'+tag+(key?' type="button" data-in-mo="'+esc(key)+'" data-m="'+esc(i.id)+'" aria-pressed="'+(i.id===sel)+'" aria-label="'+esc(i.tip.replace(/\n/g,', '))+'"':'')+' class="stk-c'+(i.open?' open':'')+(key&&i.id===sel?' on':'')+'" data-tip="'+esc(i.tip)+'"><span class="stk-v">'+(t>0?esc(K(t)):'\u2013')+'</span><div class="stk-b" style="--v:'+(t/mx*100).toFixed(1)+'%">'+
        i.parts.map(function(v,j){return v>0?'<i class="'+cl[j]+'" style="flex:'+v+'"></i>':'';}).reverse().join('')+'</div><span class="stk-x">'+esc(i.label)+'</span></'+tag+'>';
    }).join('')+'</div>';
  }
  function legend(l){return '<div class="legend sm">'+l.map(function(x){return '<span><i class="sw '+x[0]+'"></i>'+esc(x[1])+'</span>';}).join('')+'</div>';}
  function avg(a,f){return a.length?Brain.sum(a,f)/a.length:0;}

  function incomes(){
    var I=L.S.income||{};
    return Object.keys(I).sort().filter(function(k){return I[k].received>0;}).map(function(k){return {k:k,label:MON[+k.slice(5)-1],v:I[k].received};});
  }
  function kpis(N){
    var full=N.filter(function(x){return !x.open&&x.days>=14;}).slice(-6),days=Brain.sum(full,function(x){return x.days;});
    if(!full.length) return '';
    var month=Brain.sum(full,function(x){return x.rest;})/days*30,once=Brain.sum(full,function(x){return x.once;}),inc=incomes(),last=inc[inc.length-1],pay=last?last.v:0;
    var was=avg(inc.slice(-4,-1),function(x){return x.v;}),room=pay-month;
    var savings=Brain.sum(M.cyc[M.cyc.length-1].tx.filter(function(t){return t.cat==='savings';}),function(t){return t.amt;});
    var K3='<div class="kpis ins-k" style="--n:4">'+
      ui.kpi('A normal month',esc(fmt(r100(month))),'30 days, over '+full.length+' cycles',{cls:'hero'})+
      (pay?ui.kpi('Your last pay',esc(fmt(r100(pay))),inc.length>3?(pay<was?'down ':'up ')+Math.abs(Math.round((pay/was-1)*100))+'% on 3 months before':esc(last.label))+
        ui.kpi('Left over',esc(neg(r100(room))),'last pay less a normal month',{cls:room<0?'bad':''}):'')+
      ui.kpi('Big buys',esc(fmt(r100(once/days*30))),'a month, 10,000 or more each')+
      (savings>0?ui.kpi('Savings would last',(savings/month).toFixed(1)+'<small>months</small>','with no pay coming in'):'')+'</div>';
    return K3;
  }
  function bigPanel(){
    var ones=Brain.oneOffs(M.cyc).slice(0,6),ref=Brain.refunds(M.all);
    if(!ones.length&&!ref.length) return '';
    return ui.pnl('in-big','Biggest buys','10,000 or more at once','<ul class="td-tx">'+ones.map(function(o){return '<li data-tx="'+o.t.row+'" tabindex="0"><span>'+esc(o.t.name)+' <small>'+esc(o.cycle)+'</small></span><b>'+esc(fmt(o.t.amt))+'</b></li>';}).join('')+'</ul>'+
      (ref.length?'<div class="ins-sec">Came straight back</div><ul class="td-tx">'+ref.map(function(r){return '<li data-tx="'+r.out.row+'" tabindex="0"><span>'+esc(r.out.name)+' <small>'+(r.kind==='refund'?'refunded ':'borrowed, paid back ')+esc(dm(r.kind==='refund'?r.in.day:r.out.day))+'</small></span><b>'+esc(fmt(r.amt))+'</b></li>';}).join('')+'</ul>'+
      '<p class="mini">Found by an equal amount going out and coming in within 60 days. The sheet still counts it as spent.</p>':''));
  }

  // ---------------------------------------------------------------- month by month
  /* What went to one thing, or a few, each month. parts: [{k, l, c: colour class, of: transaction -> yes or no}].
     With several parts there are tabs: all of them stacked, or one at a time. A tap on a month lists its entries.
     A part with pre also covers the months before the entries began: that much in each of them. */
  var pick={};
  function monthly(id,title,meta,parts,note){
    var tab=parts.length>1&&parts.some(function(p){return p.k===st.tab[id];})?st.tab[id]:null,on=parts.filter(function(p){return !tab||p.k===tab;});
    var L=M.cyc.map(function(c,i){
      var tx=[],v=on.map(function(p){var l=c.tx.filter(p.of);tx=tx.concat(l);return Brain.sum(l,function(t){return t.amt;});});
      return {id:String(c.start),name:c.name,label:c.label,open:i===M.cyc.length-1&&c.open,parts:v,total:Brain.sum(v),tx:tx};
    });
    if(!L.some(function(m){return M.cyc.length&&m.total>0;})&&!tab) return '';
    if(on.some(function(p){return p.pre;})) L=earlier().map(function(k){
      var v=on.map(function(p){return p.pre||0;}),n=MONTHS[+k.slice(5)-1];
      return {id:k,name:n,label:n.slice(0,3),parts:v,total:Brain.sum(v),tx:[],pre:true};
    }).concat(L);
    var sel=L.filter(function(m){return m.id===pick[id];})[0],m=sel||L[L.length-1],full=L.filter(function(x){return !x.open;}),mid=Brain.median(full.map(function(x){return x.total;})),had=L.filter(function(x){return x.total>0;}).length;
    L.forEach(function(x){x.tip=x.name+(x.open?' so far':'')+'\n'+(on.length>1?on.map(function(p,i){return p.l+' '+fmt(x.parts[i]);}).join('\n')+'\nTogether '+fmt(x.total):fmt(x.total)+(x.tx.length?', '+plural(x.tx.length,'time'):''));});
    var list=sel?sel.tx.slice().sort(function(a,b){return b.amt-a.amt;}):[];
    return ui.pnl(id,title,meta,'<div class="in-big">'+esc(fmt(m.total))+'<small>'+(m.open?'so far in ':'in ')+esc(m.name)+'</small></div>'+
      '<p class="in-mid">'+(full.length>1&&mid>0?'A usual month is about '+esc(fmt(r100(mid)))+'. ':'')+esc(fmt(Brain.sum(L,function(x){return x.total;})))+' in all since '+esc(L[0].name)+(had<L.length?', in '+had+' of '+plural(L.length,'month'):'')+'.</p>'+
      stack(L,on.map(function(p){return p.c;}),160,id,sel&&sel.id)+(on.length>1?legend(on.map(function(p){return [p.c,p.l];})):'')+
      (sel?'<div class="ins-sec">'+esc(sel.name)+(list.length?', '+(list.length>10?'the 10 biggest of '+list.length:plural(list.length,'entry').replace('entrys','entries')):'')+'</div>'+(list.length?'<ul class="td-tx">'+list.slice(0,10).map(function(t){return '<li data-tx="'+t.row+'" tabindex="0"><span>'+esc(t.name)+' <small>'+esc([t.day!=null?dm(t.day):'',t.desc].filter(Boolean).join(' \u00b7 '))+'</small></span><b>'+esc(fmt(t.amt))+'</b></li>';}).join('')+'</ul>':sel.pre?'<div class="empty">The usual amount given to Mama. There are no entries from that month.</div>':'<div class="empty">Nothing that month.</div>'):'')+
      (note?'<p class="mini">'+note+'</p>':''),
      {tools:parts.length>1?'<div class="seg sm" role="group" aria-label="Show">'+[{k:'',l:'All'}].concat(parts).map(function(p){return '<button type="button" data-in-tab="'+esc(id)+'" data-k="'+esc(p.k)+'" aria-pressed="'+((tab||'')===p.k)+'">'+esc(p.l)+'</button>';}).join('')+'</div>':''});
  }
  /* The months with pay on record before the Tracking tab begins. */
  function earlier(){
    var y=Brain.ymd(M.cyc[0].start),k0=y.y+'-'+('0'+(y.m+1)).slice(-2);
    return Object.keys(window.Ledger.S.income||{}).filter(function(k){return k>='2026-01'&&k<k0;}).sort();
  }
  function spentOn(cat){return function(t){return t.cat===cat;};}
  function isGroceries(t){return t.cat==='family/home'&&/\bgrocer/i.test(t.name);}
  function homePanel(){
    var pre=earlier().map(function(k){return MONTHS[+k.slice(5)-1];});
    return monthly('in-home','Groceries, renovation and home','each month',[
      {k:'gro',l:'Groceries',c:'c4',pre:Brain.GROCERIES_BEFORE,of:function(t){return isGroceries(t);}},
      {k:'ren',l:'Renovation',c:'c5',of:spentOn('renovation')},
      {k:'fam',l:'Family/Home',c:'c3',of:function(t){return t.cat==='family/home'&&!isGroceries(t);}}],
      'Groceries are the Family/Home entries named groceries. Family/Home is everything else in that category.'+
      (pre.length?' '+esc(pre[0]+(pre.length>1?' to '+pre[pre.length-1]:''))+(pre.length>1?' are':' is')+' from before your entries began, so each counts the usual '+esc(fmt(Brain.GROCERIES_BEFORE))+' given to Mama.':''));
  }
  function foodPanel(){return monthly('in-food','Food','each month, from the Food category',[{k:'food',l:'Food',c:'c1',of:spentOn('food')}]);}
  function ridePanel(){return monthly('in-ride','InDrive','each month, from the InDrive category',[{k:'ride',l:'InDrive',c:'c8',of:function(t){return !!Logic.rideOf(t);}}]);}

  // ---------------------------------------------------------------- people
  var DRIVER='touheed',SKIP=650;
  function firstPeriod(){
    var d=M.all.reduce(function(a,t){return t.day!=null&&t.day>M.cyc[0].start-1&&t.day<a?t.day:a;},M.today),y=Brain.ymd(d);
    return Brain.num(y.y,y.m+(y.d>15?1:0),15);
  }
  function driverPanel(){
    var fee=Forecast.fee(DRIVER),from=firstPeriod(),A=Brain.driverAccount(M.all,DRIVER,fee,from,M.today);
    if(!A.paid) return '';
    var s=load(),sk=Logic.touheedSkips(M.all,M.today).filter(function(p){return p.start>=from;}),nsk=Brain.sum(sk,function(p){return p.count;}),off=s.skipOff===true?nsk*SKIP:0,over=A.over+off;
    var row=function(k,v,c){return '<div'+(c?' class="'+c+'"':'')+'><dt>'+k+'</dt><dd>'+v+'</dd></div>';};
    var ch=stack(A.per.map(function(p){return {label:p.label,open:p.end>=M.today,parts:[p.fares,p.loans],tip:'15 '+p.label+' to '+dm(p.end)+'\nTransport paid '+fmt(p.fares)+'\nLoans '+fmt(p.loans)+(p.back?'\nPaid back '+fmt(p.back):'')+'\nFee '+fmt(p.fee)+'\nRunning total '+(p.run>=0?fmt(p.run)+' ahead':fmt(-p.run)+' behind')};}),['c1','c8'],130);
    return ui.pnl('in-driver','Touheed: loans against transport','since '+esc(dm(from)),
      '<div class="in-big">'+esc(fmt(Math.abs(r10(over))))+'<small>'+(over>=0?'paid beyond the fee, so owed to you':'still to pay')+'</small></div>'+
      '<dl class="ledger">'+row('Transport paid',esc(fmt(A.fares)))+row('Loans given',esc(fmt(A.loans)))+(A.back?row('Paid back','\u2212'+esc(fmt(A.back))):'')+
        row('Fee, '+A.per.length+' periods of <input class="inline in-fee" id="in-fee" inputmode="numeric" enterkeyhint="done" autocomplete="off" value="'+esc(Math.round(fee).toLocaleString('en-US'))+'" aria-label="Fee per period">','\u2212'+esc(fmt(A.fees)))+
        (nsk?row('<label class="in-chk"><input type="checkbox" id="in-skip"'+(off?' checked':'')+'> Take off '+nsk+' skipped rides at '+esc(fmt(SKIP))+'</label>',off?'+'+esc(fmt(off)):'\u2013'):'')+'</dl>'+
      ch+legend([['c1','Transport paid'],['c8','Loans']])+
      '<p class="mini">An estimate: it assumes one full fee for every period from the 15th to the 14th, this one included, and that both kinds of payment count towards it. Correct the fee if it was different, and check the figure with Touheed before relying on it.</p>');
  }
  function peoplePanel(){
    var s=load(),P=Brain.people(M.all,s.settled).filter(function(p){return p.key!==DRIVER;}),open=P.filter(function(p){return p.bal>=1;}),done=Object.keys(s.settled);
    return ui.pnl('in-people','Others who owe you',open.length?esc(fmt(Brain.sum(open,function(p){return p.bal;}))):'',
      (open.length?'<ul class="du">'+open.map(function(p){return '<li><span class="du-n">'+esc(p.name)+'<small>lent '+esc(fmt(p.given))+(p.back?', '+esc(fmt(p.back))+' back':'')+(p.last!=null?' \u00b7 last '+esc(dm(p.last)):'')+'</small></span><b>'+esc(fmt(p.bal))+'</b><span class="in-acts"><button type="button" class="btn sm" data-in-back="'+esc(p.key)+'" data-amt="'+Math.round(p.bal)+'">Paid back</button><button type="button" class="btn sm ghost" data-in-settle="'+esc(p.key)+'">Settled</button></span></li>';}).join('')+'</ul>':'<div class="empty">Nobody else owes you anything on record.</div>')+
      '<p class="mini">From rows in the Loaned category, less money that came in with the same name in it. <b>Paid back</b> starts an entry for the sheet. <b>Settled</b> only clears it here.'+(done.length?' <button type="button" class="lnk" data-in-unsettle>Bring back '+plural(done.length,'settled name')+'</button>':'')+'</p>');
  }

  // ---------------------------------------------------------------- habits
  function yearPanel(){
    var P=Brain.prices(M.cyc,12);if(!P.length) return '';
    var mx=P[0].year;
    return ui.pnl('in-year','What your habits cost in a year','at the pace of your last 3 full cycles, change since '+esc(M.cyc[0].name),'<div class="tbl-w"><table class="tbl in-y"><thead><tr><th>Item</th><th class="n">A year</th><th class="n">One costs</th><th class="n">Change</th></tr></thead><tbody>'+
      P.map(function(e){
        var c=e.change,big=c!=null&&Math.abs(c)>=0.1;
        return '<tr data-tip="'+esc(e.name+'\n'+fmt(e.year)+' a year\nA fifth less would save '+fmt(r100(e.year/5)))+'"><td>'+esc(e.name)+'<div class="in-bar"><i style="width:'+(e.year/mx*100).toFixed(1)+'%"></i></div></td><td class="n">'+esc(fmt(r100(e.year)))+'</td><td class="n">'+(e.now?esc(fmt(r10(e.now))):'\u2013')+'</td><td class="n">'+(big?(c>0?'\u25b2 ':'\u25bc ')+Math.abs(Math.round(c*100))+'%':c==null?'\u2013':'same')+'</td></tr>';
      }).join('')+'</tbody></table></div><p class="mini">"One costs" is the middle price of your last 3 cycles, compared with your first 3. A rise can mean higher prices or that you now pick dearer ones.</p>');
  }
  function lostPanel(N){
    var t=Brain.sum(N,function(x){return x.untracked;}),b=Brain.sum(N,function(x){return x.blank;});
    if(!t) return '';
    var top=N.slice().sort(function(a,b){return b.untracked-a.untracked;})[0];
    return ui.pnl('in-lost','Money you lost track of','rows logged as untracked','<div class="in-big">'+esc(fmt(t))+'<small>since '+esc(N[0].name)+', with nothing logged on '+plural(b,'day')+'</small></div>'+
      stack(N.map(function(x){return {label:x.label,open:x.open,parts:[x.untracked],tip:x.name+'\nUntracked '+fmt(x.untracked)+'\nNothing logged on '+plural(x.blank,'day')+' of '+x.days};}),['c1'],140)+
      '<p class="mini">'+esc(top.name)+' had the most, with nothing logged on '+top.blank+' of its '+top.days+' days.</p>');
  }

  // ---------------------------------------------------------------- tidy up
  var T=[];
  function tidyPanel(){
    var s=load();T=Brain.tidy(L.S.tracking||[],M.all,M.cyc);
    var show=T.filter(function(x){return !s.skip[x.id];}),fix=show.filter(function(x){return x.fix;});
    return ui.pnl('in-tidy','Rows worth a look',show.length?'<span class="count">'+show.length+'</span>':'',
      show.length?'<ul class="ty">'+show.slice(0,12).map(function(x){
        return '<li><div class="ty-t"><b>'+esc(x.title)+'</b><small>Row '+x.row+'. '+esc(x.why)+(x.fix?' Fix: <span class="to">'+esc(x.fix.to)+'</span>':'')+'</small></div><div class="ty-a">'+(x.fix?'<button type="button" class="btn sm" data-in-fix="'+esc(x.id)+'">Fix</button>':'<button type="button" class="btn sm" data-tx="'+x.row+'">Open</button>')+'<button type="button" class="btn sm ghost" data-in-skip="'+esc(x.id)+'">It is fine</button></div></li>';
      }).join('')+'</ul>'+(show.length>12?'<p class="mini">And '+(show.length-12)+' more after these.</p>':'')+(fix.length>1?'<div class="pnl-foot"><span>Each fix changes one cell and can be undone.</span><button type="button" class="btn sm primary" data-in-fixall>Fix all '+fix.length+'</button></div>':''):'<div class="empty">Dates, names and categories all look consistent.</div>');
  }
  function show(el,m,u){
    M=m;ui=u;load();
    if(!M.cyc||!M.cyc.length){el.innerHTML='<section class="pnl"><div class="pnl-b"><div class="empty">This needs at least one month in the Tracking tab.</div></div></section>';return;}
    var N=Brain.normal(M.cyc,M.all);
    el.innerHTML=kpis(N)+'<div class="stack">'+Forecast.flow(M,ui)+'<div class="two"><div>'+homePanel()+driverPanel()+yearPanel()+'</div><div>'+foodPanel()+ridePanel()+lostPanel(N)+peoplePanel()+bigPanel()+'</div></div>'+tidyPanel()+'</div>';
    Forecast.drawFlow();
  }

  // the page is drawn again on a tap: keep the focus where it was
  function again(sel){var b=$(sel);if(b) b.focus({preventScroll:true});}
  document.addEventListener('click',function(e){
    var t=e.target.closest&&e.target.closest('button');if(!t) return;
    var v;
    if((v=t.getAttribute('data-in-tab'))){load().tab[v]=t.getAttribute('data-k');save();ui.rerender();again('[data-in-tab="'+v+'"][aria-pressed="true"]');return;}
    if((v=t.getAttribute('data-in-mo'))){var mo=t.getAttribute('data-m');pick[v]=pick[v]===mo?null:mo;ui.rerender();again('[data-in-mo="'+v+'"][data-m="'+mo+'"]');return;}
    if((v=t.getAttribute('data-in-back'))){LedgerEditor.add({dir:'in',amount:(+t.getAttribute('data-amt')).toLocaleString('en-US'),name:v.charAt(0).toUpperCase()+v.slice(1),desc:'loan paid back',cat:'influx'});return;}
    if((v=t.getAttribute('data-in-settle'))){load().settled[v]=M.today;save();ui.rerender();toast('Marked as settled here.',[{label:'Undo',run:function(){delete load().settled[v];save();ui.rerender();}}]);return;}
    if(t.hasAttribute('data-in-unsettle')){load().settled={};save();ui.rerender();return;}
    if((v=t.getAttribute('data-in-skip'))){load().skip[v]=1;save();ui.rerender();return;}
    if((v=t.getAttribute('data-in-fix'))||t.hasAttribute('data-in-fixall')){
      var l=T.filter(function(x){return x.fix&&!load().skip[x.id]&&(!v||x.id===v);}).map(function(x){return Object.assign({row:x.row},x.fix);});
      if(l.length) LedgerEditor.fixCells(l);
    }
  });
  document.addEventListener('change',function(e){
    var t=e.target;if(!t.matches) return;
    if(t.id==='in-skip'){load().skipOff=t.checked;save();ui.rerender();return;}
    if(t.id==='in-fee'){var n=Logic.num(t.value);if(isFinite(n)&&n>0) Forecast.setFee(DRIVER,Math.round(n));t.blur();ui.rerender();}
  });
  return {show:show,_budget:budget};
})();
