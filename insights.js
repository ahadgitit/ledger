/* Two workspaces built for using the sheet day to day.
   Today: what you can spend, when the money runs out against payday, quick add, what is due.
   Insights: who holds your money, what a normal month and a year of habits cost, rows to tidy.
   The figures come from Brain (brain.js) and the same budget the Forecast tab uses. */
var Insights=(function(){
  var L=window.Ledger,esc=L.esc,fmt=L.fmt,K=Viz.kfmt,MON=Logic.MON,DAY=Logic.DAY;
  var WD=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'];
  var KEY='ledger.insights.v1',M=null,ui=null,st=null,saving=false;
  function $(s,r){return (r||document).querySelector(s);}
  function $$(s,r){return Array.prototype.slice.call((r||document).querySelectorAll(s));}
  function load(){
    if(st) return st;
    try{st=JSON.parse(localStorage.getItem(KEY)||'null');}catch(e){}
    if(!st||typeof st!=='object') st={};
    st.settled=st.settled||{};st.skip=st.skip||{};st.draft=typeof st.draft==='string'?st.draft:'';
    return st;
  }
  function save(){try{localStorage.setItem(KEY,JSON.stringify(st));}catch(e){}}
  function dm(n){var d=Brain.ymd(n);return d.d+' '+MON[d.m];}
  function wd(n){return WD[Brain.ymd(n).w];}
  function r10(n){return Math.round(n/10)*10;}
  function r100(n){return Math.round(n/100)*100;}
  function neg(n){return (n<0?'\u2212':'')+fmt(Math.abs(n));}
  function hour(){return +new Intl.DateTimeFormat('en-GB',{timeZone:'Asia/Karachi',hour:'2-digit',hour12:false}).format(new Date())%24;}
  function toast(m,a){if(window.LedgerEditor) LedgerEditor.toast(m,a);}
  function plural(n,w){return n+' '+w+(n===1?'':'s');}

  // =====================================================================
  // Today
  // =====================================================================
  /* What is left per day once the bills still due are set aside, on the budget the Forecast tab keeps
     (same Remaining, same ticked bills, same payday). Today's everyday spending is added back so the
     figure for the day does not shrink as you log it; fees, groceries and big buys simply leave less to share out. */
  function budget(m){
    if(m){M=m;M.cs=Logic.subscriptions(M.cyc,M.cyc.length-1);}
    var R=Forecast._model(M);
    if(R.msg) return {msg:R.msg};
    var C=Forecast._compute(R,Object.assign({},Forecast._inputs(R),{mode:'food'}),true);
    var spentToday=Brain.sum(R.cur.tx.filter(function(t){return t.day===M.today&&Brain.everyday(t);}),function(t){return t.amt;});
    var late=Brain.lateDaily(M.cyc,M.today-R.cur.start,4),range=Brain.paydayRange(M.cyc);
    var per=function(pay){return (C.base+spentToday)/Math.max(1,pay-M.today);};
    var due=R.bills.filter(function(b){return b.on&&b.amt>0;}).map(function(b){var s=M.cs.rows.filter(function(r){return r.key===b.key;})[0];return {key:b.key,label:b.label||'Bill',amt:b.amt,when:s?s.when:null,extra:b.extra};})
      .sort(function(a,b){return (a.when==null?1e9:a.when)-(b.when==null?1e9:b.when);});
    // the last day the money covers at that everyday pace, today included
    var out=late&&late.day>0?M.today+Math.max(0,Math.floor((C.base+spentToday)/late.day)):null;
    return {R:R,C:C,free:C.base,spentToday:spentToday,day:per(R.pay),per:per,late:late,range:range,due:due,out:out};
  }
  function heroPanel(B){
    if(B.msg) return ui.pnl('td-hero','Today','','<div class="empty">'+esc(B.msg)+(/payday has passed/i.test(B.msg)?'<p><button type="button" class="btn primary" data-open-cycle>Start the new pay cycle</button></p>':'')+'</div>');
    var left=B.day-B.spentToday,over=B.free<=0;
    var head=over?'<div class="td-big">'+esc(fmt(0))+'</div><p class="td-lead">The bills still due take all of what is left until '+esc(dm(B.R.pay))+(B.free<0?', and '+esc(fmt(-B.free))+' more':'')+'.</p>':
      '<div class="td-big">'+esc(fmt(Math.max(0,r10(left))))+'<small>'+(left<0?'today, '+esc(fmt(r10(-left)))+' over':'left to spend today')+'</small></div>'+
      '<p class="td-lead">'+esc(fmt(r10(B.day)))+' a day until payday on '+esc(dm(B.R.pay))+(B.spentToday?', and '+esc(fmt(B.spentToday))+' is already spent today':', nothing spent yet today')+'.'+(left<0&&B.R.pay-M.today>1?' That leaves '+esc(fmt(r10(B.free/(B.R.pay-M.today-1))))+' a day from tomorrow.':'')+'</p>';
    var pace='';
    if(B.late&&!over){
      var short=B.R.pay-1-B.out,need=(B.late.day-B.day)*B.R.days;
      pace=short>0?'<div class="td-note"><b>At your usual pace this lasts until '+esc(dm(B.out))+'.</b> This far into a month you normally spend about '+esc(fmt(r100(B.late.day)))+' a day. Doing that until payday would take about '+esc(fmt(r100(need)))+' out of Pay myself.</div>'
        :'<div class="td-note ok"><b>You are on course.</b> Your usual pace this far into a month, about '+esc(fmt(r100(B.late.day)))+' a day, fits until payday.</div>';
    }
    var pays='';
    if(B.range&&!over){
      var opts=[['Earliest',B.range.early],['Usual',B.range.mid],['Latest',B.range.late]].filter(function(o){return o[1]>M.today;});
      if(opts.length>1) pays='<div class="td-pays">'+opts.map(function(o){return '<div><span>'+o[0]+', '+esc(dm(o[1]))+'</span><b>'+esc(fmt(r10(B.per(o[1]))))+'</b><i>a day</i></div>';}).join('')+'</div>'+
        '<p class="mini">Your last '+B.range.n+' cycles started between the '+ord(Brain.ymd(B.range.early).d)+' and the '+ord(Brain.ymd(B.range.late).d)+', so payday is a range.</p>';
    }
    return ui.pnl('td-hero','Today',esc(wd(M.today)+' '+dm(M.today)),head+runway(B)+pace+pays);
  }
  function ord(n){var t=n%100;return n+(t>10&&t<14?'th':['th','st','nd','rd'][n%10]||'th');}
  // a line from today to the latest payday: how far the money goes, bills due, and when pay may land
  function runway(B){
    if(B.out==null||!B.range) return '';
    var a=M.today,z=Math.max(B.R.pay,B.range.late)+1,x=function(d){return Math.max(0,Math.min(100,(d-a)/(z-a)*100)).toFixed(1);};
    var early=Math.max(a+1,B.range.early),end=Math.min(z,B.out+1);
    var dots=B.due.filter(function(b){return b.when!=null&&b.when>=a&&b.when<z;}).map(function(b){return '<i class="rw-b" style="left:'+x(b.when)+'%" data-tip="'+esc(b.label+'\n'+fmt(b.amt)+' due about '+dm(b.when))+'"></i>';}).join('');
    return '<div class="rw" role="img" aria-label="Money lasts until '+esc(dm(B.out))+', payday between '+esc(dm(early))+' and '+esc(dm(B.range.late))+'">'+
      '<div class="rw-t"><i class="rw-m" style="width:'+x(end)+'%" data-tip="'+esc('At your usual pace\nMoney lasts until '+dm(B.out))+'"></i>'+
      '<i class="rw-p" style="left:'+x(early)+'%;width:'+(x(B.range.late+1)-x(early)).toFixed(1)+'%" data-tip="'+esc('Payday\nBetween '+dm(early)+' and '+dm(B.range.late))+'"></i>'+dots+'</div>'+
      '<div class="legend sm"><span><i class="sw c1"></i>Money at your usual pace</span>'+(dots?'<span><i class="sw rw-bs"></i>Bill due</span>':'')+'<span><i class="sw rw-ps"></i>Payday window</span></div></div>';
  }
  function duePanel(B){
    if(B.msg) return '';
    var rows=B.due.map(function(b){
      var d=b.when==null?'':b.when<M.today?'expected '+dm(b.when):b.when===M.today?'today':dm(b.when)+', in '+plural(b.when-M.today,'day');
      return '<li><span class="du-n">'+esc(b.label)+'<small>'+esc(d||'no date')+'</small></span><b>'+esc(fmt(b.amt))+'</b>'+(b.extra?'':'<button type="button" class="btn sm" data-td-bill="'+esc(b.key)+'" data-amt="'+Math.round(b.amt)+'">Log paid</button>')+'</li>';
    }).join('');
    var tot=Brain.sum(B.due,function(b){return b.amt;});
    return ui.pnl('td-due','Still to pay',B.due.length?esc(fmt(tot))+' set aside':'',(rows?'<ul class="du">'+rows+'</ul>':'<div class="empty">Every bill for this cycle is paid.</div>')+
      '<p class="mini">Amounts are your last ones. Change them, or add a bill, on the <a href="#/forecast" data-view="forecast">Forecast tab</a>.</p>');
  }

  // ---------------------------------------------------------------- quick add
  var look=null,Q=[];
  // category and account picked by hand, kept by the text of the line until it is saved or changed
  var picked={};
  function parse(){
    Q=Brain.parseText(load().draft,M.today,look);
    var n={};
    Q.forEach(function(e){
      n[e.line]=(n[e.line]||0)+1;e.key=e.line+'#'+n[e.line];
      var p=picked[e.key]||{};
      if(p.cat){
        e.cat=p.cat;if(e.err==='Pick a category'||/^No category/.test(e.err||'')) e.err=null;
        e.amt=p.cat.toLowerCase()==='influx'?-Math.abs(e.amt):/\s\+|^\+/.test(e.line)?e.amt:Math.abs(e.amt);
      }
      if(p.mode) e.mode=p.mode;
      if(e.cat&&window.LedgerEditor) e.cat=LedgerEditor.catValue(e.cat)||e.cat;
    });
    return Q;
  }
  function quickPanel(){
    var s=load(),fr=Brain.frequents(M.all,M.today,hour(),8);
    var chips=fr.map(function(e){return '<button type="button" class="pick soft" data-td-chip="'+esc(Brain.asLine(e)+(e.mode==='Cash'?' cash':''))+'">'+esc(e.name)+(e.desc?' <span>'+esc(e.desc)+'</span>':'')+' <b>'+esc(fmt(e.amt).replace(/^Rs\s*/,''))+'</b></button>';}).join('');
    return ui.pnl('td-quick','Quick add','one line each','<textarea id="td-text" rows="3" autocapitalize="off" autocomplete="off" spellcheck="false" placeholder="lunch 670 chaat\nindrive 420 home to office cash\nyesterday snacks 300" aria-label="Entries, one per line">'+esc(s.draft)+'</textarea>'+
      (chips?'<div class="picks td-chips" aria-label="Things you log often">'+chips+'</div>':'')+
      '<div id="td-prev"></div>'+
      '<details class="notes"><summary>What you can type</summary><p>Name, amount, then any description: <b>lunch 670 chaat</b>. Add <b>cash</b>, <b>abl</b> or <b>sadapay</b> for the account, <b>yesterday</b>, <b>mon</b>, <b>22/12</b> or <b>22 dec</b> for the date, <b>#shopping</b> for the category, and <b>+</b> before the amount for money in. A line with only a date applies to the lines under it. Anything left out is taken from the last time you logged the same thing.</p></details>');
  }
  function opts(list,sel){return list.map(function(o){var v=typeof o==='string'?o:o.v,l=typeof o==='string'?o:o.l||o.v;return '<option value="'+esc(v)+'"'+(v===sel?' selected':'')+'>'+esc(l)+'</option>';}).join('');}
  function drawPrev(){
    var box=$('#td-prev');if(!box) return;
    var ta=$('#td-text');ta.style.height='auto';ta.style.height=Math.min(320,ta.scrollHeight+2)+'px';
    parse();
    if(!Q.length){box.innerHTML='';return;}
    var E=window.LedgerEditor,bad=Q.filter(function(e){return e.err;}).length,start=M.cyc.length?M.cyc[M.cyc.length-1].start:0;
    var adj=load().noAdjust!==true,ch=bad||!E?[]:E.changes(Q);
    box.innerHTML='<ul class="qa">'+Q.map(function(e){
      var noAmt=e.err==='No amount'||e.err==='No name';
      return '<li data-k="'+esc(e.key)+'"'+(e.err?' class="bad"':'')+'><div class="qa-t"><b>'+esc(e.name||'?')+'</b>'+(e.desc?' <span>'+esc(e.desc)+'</span>':'')+
        '<small>'+esc(e.day===M.today?'Today':wd(e.day)+' '+dm(e.day))+(e.day<start?' \u00b7 before '+esc(M.cyc[M.cyc.length-1].name)+' began, will still go under it':'')+(e.err?' \u00b7 <em>'+esc(e.err)+'</em>':'')+'</small></div>'+
        '<div class="qa-a'+(e.amt<0?' in':'')+'">'+(noAmt?'':(e.amt<0?'+':'')+esc(fmt(Math.abs(e.amt))))+'</div>'+
        (noAmt?'':'<div class="qa-s"><select data-td-cat aria-label="Category of '+esc(e.name)+'"><option value="">Category</option>'+opts(E?E.cats:[],e.cat)+'</select><select data-td-mode aria-label="Paid with">'+opts(E?E.modes:[],e.mode)+'</select></div>')+'</li>';
    }).join('')+'</ul>'+
      (ch.length?'<label class="adjust'+(adj?'':' off')+'"><input type="checkbox" id="td-adjust"'+(adj?' checked':'')+'><span>Also update column G</span><b>'+ch.map(function(c){return esc(c.acct)+' '+esc(neg(c.old))+(adj?' \u2192 <span class="to">'+esc(neg(c.next))+'</span>':'');}).join('<br>')+'</b></label>':'')+
      '<div class="qa-f"><button type="button" class="btn primary" id="td-save"'+(bad||saving?' disabled':'')+'>'+(saving?'Adding\u2026':'Add '+(Q.length===1?'entry':Q.length+' entries'))+'</button><button type="button" class="btn ghost" id="td-clear">Clear</button>'+
      '<span class="hint-line" id="td-hint">'+(bad?plural(bad,'line')+' need'+(bad===1?'s':'')+' fixing first.':L.hasToken()?'':'You will be asked to sign in with Google first.')+'</span></div>';
  }
  function setDraft(t){load().draft=t;save();var a=$('#td-text');if(a&&a.value!==t) a.value=t;drawPrev();}
  function addLine(l){var d=load().draft.replace(/\s+$/,'');setDraft((d?d+'\n':'')+l);}
  function saveQuick(){
    if(saving||!Q.length||Q.some(function(e){return e.err;})) return;
    var sent=load().draft,list=Q.slice();saving=true;drawPrev();
    var clear=function(){if(load().draft===sent){picked={};setDraft('');}};
    LedgerEditor.saveMany(list,load().noAdjust!==true).then(function(){saving=false;clear();drawPrev();}).catch(function(e){
      // rows that reached the sheet must not be sent twice
      saving=false;if(e&&e.code==='written') clear(); else drawPrev();
      var h=$('#td-hint'),m=e&&(e.code==='written'||!e.code)&&e.message?e.message:L.errMsg(e);
      if(h){h.textContent=m;h.classList.add('bad');}else toast(m);
    });
  }

  // ---------------------------------------------------------------- recent days, balances
  function daysPanel(){
    var D=Brain.lastDays(M.all,M.today,14),mx=Math.max.apply(null,D.map(function(d){return d.v;}).concat([1])),empty=D.filter(function(d){return !d.n&&!d.today;});
    var strip='<div class="dstrip">'+D.map(function(d){
      return '<button type="button" class="dy'+(d.n?'':d.today?' now':' none')+'" data-td-day="'+d.day+'" data-n="'+d.n+'" data-tip="'+esc(wd(d.day)+' '+dm(d.day)+'\n'+(d.n?plural(d.n,'entry').replace('entrys','entries')+', '+fmt(d.v)+' spent':'Nothing logged'+(d.today?' yet':'. Tap to add')))+'">'+
        '<span class="dy-b"><i style="height:'+(d.v?Math.max(6,Math.sqrt(d.v/mx)*100).toFixed(0):0)+'%"></i></span><span class="dy-w">'+wd(d.day).charAt(0)+'</span><span class="dy-d">'+Brain.ymd(d.day).d+'</span></button>';
    }).join('')+'</div>';
    var show=load().dayShown,day=show!=null&&D.some(function(d){return d.day===show&&d.n;})?show:null;
    if(day==null){var w=D.filter(function(d){return d.n;}).pop();day=w?w.day:null;}
    var tx=day==null?[]:M.all.filter(function(t){return t.day===day;}).slice().reverse();
    return ui.pnl('td-days','Last 14 days',empty.length?plural(empty.length,'day')+' with nothing logged':'every day logged',strip+
      (tx.length?'<div class="ins-sec">'+esc(day===M.today?'Today':wd(day)+' '+dm(day))+'</div><ul class="td-tx">'+tx.map(function(t){return '<li data-tx="'+t.row+'" tabindex="0"><span>'+esc(t.name)+(t.desc?' <small>'+esc(t.desc)+'</small>':'')+'</span><b'+(t.amt<0?' class="good"':'')+'>'+(t.amt<0?'+':'')+esc(fmt(Math.abs(t.amt)))+'</b></li>';}).join('')+'</ul>':'')+
      '<p class="mini">Tap a day to see its entries, or an empty one to add to it. Bar heights are compressed so small days still show.</p>');
  }
  function balPanel(){
    var c=M.cyc[M.cyc.length-1],b=c&&c.bal;
    if(!b||!b.acc) return '';
    var keys=Object.keys(b.acc);if(!keys.length) return '';
    var off=b.offset;
    return ui.pnl('td-bal','Does this match your accounts?','','<div class="td-accs">'+keys.map(function(k){return '<button type="button" data-open-bal="'+esc(c.name)+'" data-acct="'+esc(k)+'"><span>'+esc(k)+'</span><b>'+esc(neg(b.acc[k]))+'</b></button>';}).join('')+'</div>'+
      '<p class="mini">'+(off!=null&&isFinite(off)&&Math.abs(off)>=1?'The sheet is '+esc(fmt(Math.abs(off)))+' away from your entries. ':'Your entries and balances agree. ')+'Tap an account to type what it really holds.</p>');
  }
  function todayView(){
    var B=budget();
    look=Object.assign(Brain.lookup(M.all),{guess:function(n){return window.LedgerEditor?LedgerEditor.guess(n):null;},cats:(window.LedgerEditor?LedgerEditor.cats:[]).map(function(c){return c.v;})});
    return '<div class="two td"><div>'+heroPanel(B)+(window.Weeks?Weeks.card(M,ui):'')+daysPanel()+'</div><div>'+quickPanel()+duePanel(B)+balPanel()+'</div></div>';
  }

  // =====================================================================
  // Insights
  // =====================================================================
  // stacked columns: items [{label, tip, parts: [value…]}], classes per part
  function stack(items,cl,h){
    var mx=Math.max.apply(null,items.map(function(i){return Brain.sum(i.parts,function(v){return Math.max(0,v);});}).concat([1]));
    return '<div class="stk" style="height:'+(h||150)+'px">'+items.map(function(i){
      var t=Brain.sum(i.parts,function(v){return Math.max(0,v);});
      return '<div class="stk-c'+(i.open?' open':'')+'" data-tip="'+esc(i.tip)+'"><span class="stk-v">'+(t>0?esc(K(t)):'\u2013')+'</span><div class="stk-b" style="height:'+(t/mx*100).toFixed(1)+'%">'+
        i.parts.map(function(v,j){return v>0?'<i class="'+cl[j]+'" style="flex:'+v+'"></i>':'';}).reverse().join('')+'</div><span class="stk-x">'+esc(i.label)+'</span></div>';
    }).join('')+'</div>';
  }
  function legend(l){return '<div class="legend sm">'+l.map(function(x){return '<span><i class="sw '+x[0]+'"></i>'+esc(x[1])+'</span>';}).join('')+'</div>';}
  function avg(a,f){return a.length?Brain.sum(a,f)/a.length:0;}

  function incomes(){
    var I=L.S.income||{};
    return Object.keys(I).sort().filter(function(k){return I[k].received>0;}).map(function(k){return {k:k,label:MON[+k.slice(5)-1],v:I[k].received};});
  }
  function monthPanel(N){
    var full=N.filter(function(x){return !x.open&&x.days>=14;}).slice(-6),days=Brain.sum(full,function(x){return x.days;});
    if(!full.length) return {html:'',month:0};
    var month=Brain.sum(full,function(x){return x.rest;})/days*30,once=Brain.sum(full,function(x){return x.once;}),inc=incomes(),last=inc[inc.length-1],pay=last?last.v:0;
    var was=avg(inc.slice(-4,-1),function(x){return x.v;}),room=pay-month,big=once/days*30;
    var savings=Brain.sum(M.cyc[M.cyc.length-1].tx.filter(function(t){return t.cat==='savings';}),function(t){return t.amt;});
    var K3='<div class="kpis ins-k" style="--n:4">'+
      ui.kpi('A normal month',esc(fmt(r100(month))),'30 days, over '+full.length+' cycles',{cls:'hero'})+
      (pay?ui.kpi('Your last pay',esc(fmt(r100(pay))),inc.length>3?(pay<was?'down ':'up ')+Math.abs(Math.round((pay/was-1)*100))+'% on 3 months before':esc(last.label))+
        ui.kpi('Left over',esc(neg(r100(room))),'last pay less a normal month',{cls:room<0?'bad':''}):'')+
      ui.kpi('Big buys',esc(fmt(r100(once/days*30))),'a month, 10,000 or more each')+
      (savings>0?ui.kpi('Savings would last',(savings/month).toFixed(1)+'<small>months</small>','with no pay coming in'):'')+'</div>';
    var ch=stack(N.map(function(x){return {label:x.label,open:x.open,parts:[x.rest,x.once,x.pass],tip:x.name+(x.open?' so far':'')+', '+plural(x.days,'day')+'\nNormal spending '+fmt(x.rest)+(x.once?'\nBig buys '+fmt(x.once):'')+(x.pass?'\nCame straight back '+fmt(x.pass):'')+'\nRecorded in the sheet '+fmt(x.spent)};}),['c1','c4','cn'],170);
    var ones=Brain.oneOffs(M.cyc).slice(0,6);
    var ref=Brain.refunds(M.all);
    var say=pay&&once>0?(room>0?'<p class="ins-say">Your last pay covers a normal month with about '+esc(fmt(r100(room)))+' to spare. Big buys have averaged '+esc(fmt(r100(big)))+' a month'+(big>room?', so at this pay, going on like that would take about '+esc(fmt(r100(big-room)))+' a month out of savings.':'.')+'</p>'
      :'<p class="ins-say">Normal spending alone is about '+esc(fmt(r100(-room)))+' a month more than your last pay.</p>'):'';
    return {month:month,kpis:K3,html:ui.pnl('in-month','What a month really costs','big buys and refunded money set apart',say+ch+legend([['c1','Normal spending'],['c4','Big buys'],['cn','Came straight back']])+
      '<div class="in-two"><div><div class="ins-sec">Biggest buys</div><ul class="td-tx">'+ones.map(function(o){return '<li data-tx="'+o.t.row+'" tabindex="0"><span>'+esc(o.t.name)+' <small>'+esc(o.cycle)+'</small></span><b>'+esc(fmt(o.t.amt))+'</b></li>';}).join('')+'</ul></div>'+
      '<div><div class="ins-sec">Came straight back</div>'+(ref.length?'<ul class="td-tx">'+ref.map(function(r){return '<li data-tx="'+r.out.row+'" tabindex="0"><span>'+esc(r.out.name)+' <small>'+(r.kind==='refund'?'refunded ':'borrowed, paid back ')+esc(dm(r.kind==='refund'?r.in.day:r.out.day))+'</small></span><b>'+esc(fmt(r.amt))+'</b></li>';}).join('')+'</ul>':'<div class="empty">Nothing found.</div>')+
      '<p class="mini">Found by an equal amount going out and coming in within 60 days. The sheet still counts it as spent.</p></div></div>')};
  }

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
  function splurgePanel(){
    var S=Brain.splurge(M.cyc,4),full=S.filter(function(x){return !x.open;}),cur=S[S.length-1];
    if(!Brain.sum(S,function(x){return x.total;})) return '';
    var a=avg(full.slice(-4),function(x){return x.early;});
    return ui.pnl('in-splurge','First 4 days after payday','shopping, fun and toiletries',(cur.open?'<div class="in-big">'+esc(fmt(cur.early))+'<small>in the first 4 days this cycle'+(a?', against '+esc(fmt(r100(a)))+' on average before':'')+'</small></div>':'')+
      stack(S.map(function(x){return {label:x.label,open:x.open,parts:[x.early,x.total-x.early],tip:x.name+'\nFirst 4 days '+fmt(x.early)+'\nRest of the cycle '+fmt(x.total-x.early)+(x.rows.length?'\n'+x.rows.slice().sort(function(p,q){return q.amt-p.amt;}).slice(0,4).map(function(t){return t.name+' '+fmt(t.amt);}).join('\n'):'')};}),['c5','cn'],140)+legend([['c5','First 4 days'],['cn','Rest of the cycle']]));
  }
  function homePanel(){
    var H=Brain.homeCosts(M.cyc),full=H.slice(0,-1);
    if(!Brain.sum(H,function(h){return h.total;})) return '';
    var a=avg(full.slice(-6),function(h){return h.total;}),reg=avg(full.slice(-6),function(h){return h.groceries+h.small;});
    return ui.pnl('in-home','What home costs you','groceries, milk, petrol, generator, renovation','<div class="in-big">'+esc(fmt(r100(a)))+'<small>a cycle on average, '+esc(fmt(r100(reg)))+' of it regular</small></div>'+
      stack(H.map(function(h,i){return {label:h.label,open:i===H.length-1,parts:[h.groceries,h.small,h.big],tip:h.name+'\nGroceries '+fmt(h.groceries)+'\nSmaller home costs '+neg(h.small)+'\nBig ones '+fmt(h.big)};}),['c4','c3','cn'],140)+legend([['c4','Groceries'],['c3','Milk, petrol, repairs and such'],['cn','10,000 or more at once']])+
      '<p class="mini">Gathered from Family/Home, Utilities, Renovation and the names of the rows, so it cuts across your categories.</p>');
  }
  function lostPanel(N){
    var t=Brain.sum(N,function(x){return x.untracked;}),b=Brain.sum(N,function(x){return x.blank;});
    if(!t) return '';
    var top=N.slice().sort(function(a,b){return b.untracked-a.untracked;})[0];
    return ui.pnl('in-lost','Money you lost track of','rows logged as untracked','<div class="in-big">'+esc(fmt(t))+'<small>since '+esc(N[0].name)+', with nothing logged on '+plural(b,'day')+'</small></div>'+
      stack(N.map(function(x){return {label:x.label,open:x.open,parts:[x.untracked],tip:x.name+'\nUntracked '+fmt(x.untracked)+'\nNothing logged on '+plural(x.blank,'day')+' of '+x.days};}),['c1'],140)+
      '<p class="mini">'+esc(top.name)+' had the most, with nothing logged on '+top.blank+' of its '+top.days+' days. The Today tab shows empty days so you can fill them while you remember.</p>');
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
  function insightsView(){
    var N=Brain.normal(M.cyc,M.all),mp=monthPanel(N),d=driverPanel();
    return (mp.kpis||'')+'<div class="stack">'+mp.html+'<div class="two"><div>'+d+yearPanel()+'</div><div>'+peoplePanel()+splurgePanel()+homePanel()+lostPanel(N)+'</div></div>'+tidyPanel()+'</div>';
  }

  // =====================================================================
  function show(view,el,m,u){
    M=m;ui=u;load();
    if(!M.cyc||!M.cyc.length){el.innerHTML='<section class="pnl"><div class="pnl-b"><div class="empty">This needs at least one month in the Tracking tab.</div></div></section>';return;}
    M.cs=Logic.subscriptions(M.cyc,M.cyc.length-1);
    if(view==='today'){el.innerHTML=todayView();drawPrev();}
    else el.innerHTML=insightsView();
  }
  // the name, words and account a bill was logged with last time
  function lastBill(key){return M.all.filter(function(t){return Logic.subKey(t)===key&&t.amt>0;}).pop();}
  function toQuick(){var q=$('#td-quick');if(q) q.scrollIntoView({block:'nearest',behavior:matchMedia('(prefers-reduced-motion:reduce)').matches?'auto':'smooth'});}

  document.addEventListener('click',function(e){
    var t=e.target.closest&&e.target.closest('button');if(!t) return;
    var v;
    if((v=t.getAttribute('data-td-chip'))!=null){addLine(v);return;}
    if(t.id==='td-save') return saveQuick();
    if(t.id==='td-clear'){var was=load().draft;picked={};setDraft('');toast('Cleared.',[{label:'Undo',run:function(){setDraft(was);}}]);return;}
    if((v=t.getAttribute('data-td-bill'))){
      var b=lastBill(v);if(!b) return;
      addLine(Brain.asLine({name:b.name.trim(),desc:b.desc.trim()},+t.getAttribute('data-amt'))+(b.mode?' '+b.mode.toLowerCase():''));toQuick();return;
    }
    if((v=t.getAttribute('data-td-day'))){
      if(+t.getAttribute('data-n')){load().dayShown=+v;save();ui.rerender();return;}
      var d=Brain.ymd(+v);addLine(+v===M.today?'today':d.d+' '+MON[d.m].toLowerCase());
      toQuick();var a=$('#td-text');if(a){setDraft(load().draft+'\n');a.focus();a.setSelectionRange(a.value.length,a.value.length);}return;
    }
    if((v=t.getAttribute('data-in-back'))){addLine('+'+(+t.getAttribute('data-amt')).toLocaleString('en-US')+' from '+v);location.hash='#/today';return;}
    if((v=t.getAttribute('data-in-settle'))){load().settled[v]=M.today;save();ui.rerender();toast('Marked as settled here.',[{label:'Undo',run:function(){delete load().settled[v];save();ui.rerender();}}]);return;}
    if(t.hasAttribute('data-in-unsettle')){load().settled={};save();ui.rerender();return;}
    if((v=t.getAttribute('data-in-skip'))){load().skip[v]=1;save();ui.rerender();return;}
    if((v=t.getAttribute('data-in-fix'))||t.hasAttribute('data-in-fixall')){
      var l=T.filter(function(x){return x.fix&&!load().skip[x.id]&&(!v||x.id===v);}).map(function(x){return Object.assign({row:x.row},x.fix);});
      if(l.length) LedgerEditor.fixCells(l);
    }
  });
  document.addEventListener('input',function(e){if(e.target.id==='td-text'){load().draft=e.target.value;save();drawPrev();}});
  document.addEventListener('keydown',function(e){if(e.target.id==='td-text'&&e.key==='Enter'&&(e.ctrlKey||e.metaKey)){e.preventDefault();saveQuick();}});
  document.addEventListener('change',function(e){
    var t=e.target;if(!t.matches) return;
    if(t.matches('[data-td-cat],[data-td-mode]')){
      var k=t.closest('li').getAttribute('data-k');picked[k]=picked[k]||{};picked[k][t.hasAttribute('data-td-cat')?'cat':'mode']=t.value;drawPrev();return;
    }
    if(t.id==='td-adjust'){load().noAdjust=!t.checked;save();drawPrev();return;}
    if(t.id==='in-skip'){load().skipOff=t.checked;save();ui.rerender();return;}
    if(t.id==='in-fee'){var n=Logic.num(t.value);if(isFinite(n)&&n>0) Forecast.setFee(DRIVER,Math.round(n));t.blur();ui.rerender();}
  });
  return {show:show,_budget:budget};
})();
