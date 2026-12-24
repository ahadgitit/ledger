/* Weeks: what each week cost and where it went. Pick a week, a day or a category and everything on the page
   follows. Comparisons are against the usual week (the middle value of the 8 full weeks before), cut at the same
   weekday while a week is still running. The sums come from Brain (brain.js). */
var Weeks=(function(){
  var L=window.Ledger,esc=L.esc,fmt=L.fmt,K=Viz.kfmt,MON=Logic.MON;
  var WD=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],WDF=['Sunday','Monday','Tuesday','Wednesday','Thursday','Friday','Saturday'];
  var KEY='ledger.weeks.v1',M=null,ui=null,st=null,W=[],SHOW=[];
  // what is picked right now: a week (its first day), a day (0-6) and a category, and which rows are open
  var P={week:null,day:null,cat:null,open:{}};
  function $(s,r){return (r||document).querySelector(s);}
  function load(){
    if(st) return st;
    try{st=JSON.parse(localStorage.getItem(KEY)||'null');}catch(e){}
    if(!st||typeof st!=='object') st={};
    st.dow=[0,1,5,6].indexOf(st.dow)>=0?st.dow:1;st.lens=st.lens==='day'?'day':'all';st.n=[8,16,99].indexOf(st.n)>=0?st.n:16;st.cap=st.cap&&typeof st.cap==='object'?st.cap:{};
    return st;
  }
  function save(){try{localStorage.setItem(KEY,JSON.stringify(st));}catch(e){}}
  function dm(n){var d=Brain.ymd(n);return d.d+' '+MON[d.m];}
  function span(w){var a=Brain.ymd(w.start),b=Brain.ymd(w.end);return a.m===b.m?a.d+'\u2013'+b.d+' '+MON[b.m]:a.d+' '+MON[a.m]+' \u2013 '+b.d+' '+MON[b.m];}
  function r10(n){return Math.round(n/10)*10;}
  function diff(d){return Math.abs(d)<10?'same as usual':fmt(r10(Math.abs(d)))+(d>0?' more':' less')+' than usual';}
  function pc(a,b){var p=b>0?a/b*100:0;return p>0&&p<1?'<1%':Math.round(p)+'%';}
  function plural(n,w){return n+' '+w+(n===1?'':w==='entry'?'':'s');}
  function entries(n){return n+(n===1?' entry':' entries');}
  function seg(name,opts,val,label){return '<div class="seg sm" role="group" aria-label="'+esc(label)+'">'+opts.map(function(o){return '<button type="button" data-wk-'+name+'="'+o[0]+'" aria-pressed="'+(String(val)===String(o[0]))+'">'+esc(o[1])+'</button>';}).join('')+'</div>';}

  /* The categories that get their own colour in the stacks: the six biggest over the whole record among those that
     have a fixed colour, in the fixed colour order. The rest share grey, so no colour ever changes its meaning. */
  function shownCats(){
    var t={};W.forEach(function(w){Object.keys(w.cat).forEach(function(k){t[k]=(t[k]||0)+Math.max(0,w.cat[k]);});});
    return Object.keys(t).filter(function(k){return ui.cls(ui.cat(k))!=='cn';}).sort(function(a,b){return t[b]-t[a];}).slice(0,6)
      .sort(function(a,b){return ui.cls(ui.cat(a))<ui.cls(ui.cat(b))?-1:1;});
  }
  function parts(cat){
    var o=SHOW.map(function(k){return {c:ui.cls(ui.cat(k)),k:k,v:Math.max(0,cat[k]||0)};}),rest=0;
    Object.keys(cat).forEach(function(k){if(SHOW.indexOf(k)<0) rest+=Math.max(0,cat[k]);});
    o.push({c:'cn',k:'',v:rest});return o;
  }
  function stackHTML(cat){return parts(cat).filter(function(p){return p.v>0;}).reverse().map(function(p){return '<i class="'+p.c+(P.cat!=null&&P.cat!==p.k&&!(p.k===''&&SHOW.indexOf(P.cat)<0)?' dim':'')+'" style="flex:'+p.v+'"></i>';}).join('');}
  function legend(){
    var other=W.some(function(w){return Object.keys(w.cat).some(function(k){return SHOW.indexOf(k)<0&&w.cat[k]>0;});});
    return '<div class="legend sm">'+SHOW.map(function(k){return '<span><i class="sw '+ui.cls(ui.cat(k))+'"></i>'+esc(ui.cat(k))+'</span>';}).join('')+(other?'<span><i class="sw cn"></i>Everything else</span>':'')+'</div>';
  }
  function topLines(cat,n){
    return Object.keys(cat).filter(function(k){return cat[k]>0;}).sort(function(a,b){return cat[b]-cat[a];}).slice(0,n).map(function(k){return ui.cat(k)+' '+fmt(cat[k]);}).join('\n');
  }
  function catOf(tx){var c={};tx.forEach(function(t){c[t.cat]=(c[t.cat]||0)+t.amt;});return c;}

  // ---------------------------------------------------------------- the picked week
  function setup(m,u){
    M=m;ui=u;load();
    W=Brain.weekly(M.all,M.cyc,M.today,st.dow,st.lens);SHOW=shownCats();
  }
  function pickWeek(){
    var i=W.findIndex(function(w){return w.start===P.week;});
    if(i<0) i=W.length-1;
    P.week=W[i].start;return i;
  }
  // days of a week that have happened, today included
  function gone(w){return Math.min(7,M.today-w.start+1);}
  function bar(i){
    var w=W[i],sel='<select id="wk-pick" aria-label="Week">'+W.slice().reverse().map(function(x,j){return '<option value="'+x.start+'"'+(x.start===w.start?' selected':'')+'>'+esc((j===0?'This week, ':j===1?'Last week, ':'')+span(x))+'</option>';}).join('')+'</select>';
    return '<div class="wk-bar"><div class="wk-nav"><button type="button" class="btn icon" data-wk-step="-1" aria-label="Week before"'+(i===0?' disabled':'')+'>\u2039</button>'+sel+
      '<button type="button" class="btn icon" data-wk-step="1" aria-label="Week after"'+(i===W.length-1?' disabled':'')+'>\u203a</button></div>'+
      seg('lens',[['all','Everything'],['day','Everyday only']],st.lens,'What to count')+
      '<label class="wk-dow">Weeks start <select id="wk-dow">'+[[1,'Mon'],[0,'Sun'],[6,'Sat'],[5,'Fri']].map(function(o){return '<option value="'+o[0]+'"'+(o[0]===st.dow?' selected':'')+'>'+o[1]+'</option>';}).join('')+'</select></label>'+
      '<p class="mini">'+(st.lens==='day'?'Leaves out bills, fees, groceries, loans, single buys of 10,000 or more and money that came straight back.':'Everything recorded as spent. Savings, transfers and money in are not counted.')+'</p></div>';
  }
  function hero(i,U){
    var w=W[i],n=gone(w),d=w.total-U.total,big=w.tx.slice().sort(function(a,b){return b.amt-a.amt;})[0],top=Object.keys(w.cat).sort(function(a,b){return w.cat[b]-w.cat[a];})[0];
    var by=w.open&&n<7?' by '+WDF[Brain.ymd(w.start+n-1).w]:'';
    var say=[];
    if(top&&w.cat[top]>0) say.push('<b>'+esc(ui.cat(top))+'</b> took '+pc(w.cat[top],w.total)+' of it.');
    if(big) say.push('The biggest single one was <b>'+esc(big.name)+'</b> at '+esc(fmt(big.amt))+' on '+WDF[Brain.ymd(big.day).w]+'.');
    var stats=[['A day',fmt(r10(w.total/n)),n<7?'over '+plural(n,'day')+' so far':'over 7 days'],
      ['Usual'+by,U.n?fmt(r10(U.total)):'\u2013',U.n?'middle of '+U.n+' full weeks':'no earlier weeks'],
      w.open&&n<7&&U.n?['Heading for',fmt(r10(w.total+U.rest)),'if the rest is as usual']:['Entries',String(w.tx.length),plural(Object.keys(w.seen).length,'day')+' with something logged']];
    var room='';
    if(w.open&&window.Insights&&st.dow!=null){
      var B=Insights._budget(M);
      if(!B.msg&&B.free>0){
        var left=Math.min(6-(n-1),B.R.pay-1-M.today),r=B.day-B.spentToday+B.day*left;
        room='<div class="td-note'+(r>0?' ok':'')+'"><b>'+(r>0?esc(fmt(r10(r)))+' left for the rest of this week.':'This week\u2019s share is used up.')+'</b> The Today tab\u2019s budget is '+esc(fmt(r10(B.day)))+' a day until payday, with bills set aside.</div>';
      }
    }
    return ui.pnl('wk-hero',w.open?'This week':'Week of '+dm(w.start),esc(span(w))+(w.part?' \u00b7 records start '+esc(dm(M.cyc[0].start)):''),
      '<div class="td-big">'+esc(fmt(w.total))+'<small>'+(U.n?esc(diff(d))+esc(by):'spent')+'</small></div>'+
      (say.length?'<p class="td-lead">'+say.join(' ')+'</p>':'<p class="td-lead">Nothing logged'+(w.open?' yet':'')+'.</p>')+
      '<div class="td-pays">'+stats.map(function(s){return '<div><span>'+esc(s[0])+'</span><b>'+esc(s[1])+'</b><em>'+esc(s[2])+'</em></div>';}).join('')+'</div>'+room+capLine(w)+
      '<div class="pnl-foot"><button type="button" class="btn sm" data-wk-copy>Copy summary</button></div>');
  }
  function capLine(w){
    var c=st.cap._all;
    return '<div class="wk-cap"><label>Weekly limit <span class="fp-in"><span>Rs</span><input class="inline" data-wk-cap="_all" inputmode="numeric" enterkeyhint="done" autocomplete="off" placeholder="none" value="'+(c?c.toLocaleString('en-US'):'')+'"></span></label>'+(c?meter(w.total,c):'<span class="mini">Set one to see each week against it.</span>')+'</div>';
  }
  function meter(v,c){
    var over=v>c;
    return '<div class="wk-m'+(over?' over':'')+'"><div><i style="width:'+Math.min(100,v/c*100).toFixed(1)+'%"></i></div><span>'+(over?'\u25b2 '+esc(fmt(v-c))+' over '+esc(fmt(c)):esc(fmt(c-v))+' left of '+esc(fmt(c)))+'</span></div>';
  }

  // columns for the 7 days; the dash is the usual for that weekday
  function days(i,U){
    var w=W[i],n=gone(w),by=[0,1,2,3,4,5,6].map(function(d){return w.tx.filter(function(t){return t.day-w.start===d;});});
    var mx=Math.max.apply(null,by.map(function(l){return Math.max(0,Brain.sum(l,function(t){return t.amt;}));}).concat(U.day,[1]));
    return ui.pnl('wk-days','Day by day','tap a day',
      '<div class="wd" role="group" aria-label="Days of the week">'+by.map(function(l,d){
        var v=Brain.sum(l,function(t){return t.amt;}),day=w.start+d,later=d>=n,blank=!later&&!w.seen[d]&&day>=M.cyc[0].start;
        return '<button type="button" class="wd-c'+(P.day===d?' on':'')+(day===M.today?' now':'')+'" data-wk-day="'+d+'" aria-pressed="'+(P.day===d)+'"'+(later?' disabled':'')+' data-tip="'+esc(WDF[Brain.ymd(day).w]+' '+dm(day)+'\n'+(later?'Still to come':blank?'Nothing logged':fmt(v)+' in '+entries(l.length))+(U.n?'\nUsual '+fmt(r10(U.day[d])):'')+(l.length?'\n'+topLines(catOf(l),4):''))+'">'+
          '<span class="wd-p"><span class="stk-v">'+(later?'':blank?'none':esc(K(v)))+'</span><span class="stk-b" style="height:'+(Math.max(0,v)/mx*100).toFixed(1)+'%">'+stackHTML(catOf(l))+'</span>'+(U.n&&U.day[d]>0?'<u style="bottom:'+(U.day[d]/mx*100).toFixed(1)+'%"></u>':'')+'</span>'+
          '<span class="wd-x">'+WD[Brain.ymd(day).w]+'<small>'+Brain.ymd(day).d+'</small></span></button>';
      }).join('')+'</div>'+legend()+(U.n?'<div class="legend sm"><span><i class="wk-dash"></i>Usual for that weekday</span></div>':''));
  }

  // ---------------------------------------------------------------- where it went
  function where(i,U){
    var w=W[i],n0=gone(w),tx=w.tx.filter(function(t){return P.day==null||t.day-w.start===P.day;}),cat=catOf(tx),tot=Brain.sum(Object.keys(cat),function(k){return Math.max(0,cat[k]);});
    var keys=Object.keys(cat).sort(function(a,b){return cat[b]-cat[a];}),mx=keys.length?Math.max(cat[keys[0]],1):1;
    var seg0=parts(cat).filter(function(p){return p.v>0;});
    var rows=keys.map(function(k){
      var open=P.open[k]||P.cat===k,v=cat[k],u=U.cat(k),c=st.cap[k],l=tx.filter(function(t){return t.cat===k;}),it={};
      l.forEach(function(t){var n=Brain.itemName(t),e=it[n]||(it[n]={n:n,v:0,tx:[]});e.v+=t.amt;e.tx.push(t);});
      var det=open?'<div class="wh-d">'+Object.keys(it).map(function(n){return it[n];}).sort(function(a,b){return b.v-a.v;}).map(function(e){
          return '<div class="wh-i"><div class="wh-in"><span>'+esc(e.n)+(e.tx.length>1?' <small>'+e.tx.length+'\u00d7</small>':'')+'</span><b>'+esc(fmt(e.v))+'</b></div><ul class="td-tx">'+e.tx.slice().sort(function(a,b){return a.day-b.day;}).map(function(t){return '<li data-tx="'+t.row+'" tabindex="0"><span>'+WD[Brain.ymd(t.day).w]+' '+Brain.ymd(t.day).d+' <small>'+esc([t.desc,t.mode].filter(Boolean).join(' \u00b7 '))+'</small></span><b>'+esc(fmt(t.amt))+'</b></li>';}).join('')+'</ul></div>';
        }).join('')+'<div class="wk-cap"><label>Weekly limit for '+esc(ui.cat(k))+' <span class="fp-in"><span>Rs</span><input class="inline" data-wk-cap="'+esc(k)+'" inputmode="numeric" enterkeyhint="done" autocomplete="off" placeholder="none" value="'+(c?c.toLocaleString('en-US'):'')+'"></span></label></div></div>':'';
      return '<li class="wh'+(open?' open':'')+'"><button type="button" class="wh-b" data-wk-cat="'+esc(k)+'" aria-expanded="'+!!open+'"><span class="wh-n"><i class="sw '+ui.cls(ui.cat(k))+'"></i>'+esc(ui.cat(k))+'</span><span class="wh-p">'+pc(v,tot)+'</span><b>'+esc(fmt(v))+'</b>'+
        '<span class="wh-bar"><i class="'+ui.cls(ui.cat(k))+'" style="width:'+(Math.max(0,v)/mx*100).toFixed(1)+'%"></i></span>'+
        (P.day==null&&U.n?'<span class="wh-u">'+(u<10&&v>=10?(n0<7?'usually nothing yet by this day':'nothing in most weeks'):esc(diff(v-u)))+'</span>':'')+'</button>'+(c&&P.day==null?meter(v,c):'')+det+'</li>';
    }).join('');
    // categories a usual week has that this one does not
    var miss=P.day==null&&U.n?Object.keys(W.reduce(function(a,x){Object.keys(x.cat).forEach(function(k){a[k]=1;});return a;},{})).filter(function(k){return !(cat[k]>0)&&U.cat(k)>=100;}):[];
    return ui.pnl('wk-where','Where it went',P.day!=null?esc(WDF[Brain.ymd(w.start+P.day).w]+' '+dm(w.start+P.day)):esc(span(w)),
      (keys.length?'<div class="wh-seg" role="img" aria-label="'+esc(topLines(cat,8).replace(/\n/g,', '))+'">'+seg0.map(function(p){return '<i class="'+p.c+'" style="flex:'+p.v+'" data-tip="'+esc((p.k?ui.cat(p.k):'Everything else')+'\n'+fmt(p.v)+', '+pc(p.v,tot))+'"></i>';}).join('')+'</div><ul class="whs">'+rows+'</ul>':'<div class="empty">Nothing spent'+(P.day!=null?' that day':'')+'.</div>')+
      (miss.length?'<p class="mini">Nothing on '+esc(miss.map(function(k){return ui.cat(k)+' (usually '+fmt(r10(U.cat(k)))+')';}).join(', '))+(gone(w)<7?' so far':'')+'.</p>':'')+(keys.length&&P.day==null&&U.n?'<p class="mini">Usual is the middle of the '+U.n+' full weeks before'+(n0<7?', up to the same day':'')+'. Each category has its own middle, so they do not add up to the usual week.</p>':''),
      {tools:P.day!=null?'<button type="button" class="btn sm" data-wk-day="'+P.day+'">Show the whole week</button>':''});
  }

  // ---------------------------------------------------------------- over time
  function history(i){
    var L0=W.slice(-st.n),mx=Math.max.apply(null,L0.map(function(w){return P.cat!=null?w.cat[P.cat]||0:w.total;}).concat([1])),cap=st.cap[P.cat==null?'_all':P.cat]||0;
    var full=L0.filter(function(w){return !w.open&&!w.part;}),val=function(w){return Math.max(0,P.cat!=null?w.cat[P.cat]||0:w.total);},mid=Brain.median(full.map(val));
    // one week with a generator in it would flatten the rest: such columns are cut and say so
    var lim=full.length>5&&mid>0&&mx>mid*3?mid*3:mx;
    if(cap&&cap<=lim*1.5) lim=Math.max(lim,cap*1.05);
    var pay={};M.cyc.forEach(function(c){pay[Brain.weekStart(c.start,st.dow)]=c;});
    return ui.pnl('wk-hist','Week after week',P.cat!=null?esc(ui.cat(P.cat)):'tap a week',
      '<div class="wh-s"><div class="wh-plot" style="min-width:'+(L0.length*26)+'px">'+
      '<u class="wh-mid" style="bottom:calc(32px + (100% - 66px)*'+(mid/lim).toFixed(4)+')"></u>'+
      (cap&&cap<=lim?'<u class="wh-lim" style="bottom:calc(32px + (100% - 66px)*'+(cap/lim).toFixed(4)+')"><em>limit '+esc(K(cap))+'</em></u>':'')+
      L0.map(function(w,j){
        var v=val(w),cut=v>lim,c=P.cat!=null?(function(o){o[P.cat]=w.cat[P.cat]||0;return o;})({}):w.cat,d=Brain.ymd(w.start),pr=j&&Brain.ymd(L0[j-1].start).m===d.m;
        return '<button type="button" class="wh-c'+(w.start===P.week?' on':'')+(w.open?' open':'')+'" data-wk-go="'+w.start+'" aria-label="'+esc(span(w)+', '+fmt(v))+'" aria-pressed="'+(w.start===P.week)+'" data-tip="'+esc(span(w)+(w.open?', so far':'')+(w.part?', from '+dm(M.cyc[0].start):'')+'\n'+fmt(v)+(P.cat==null?'\n'+topLines(w.cat,5):'')+(pay[w.start]?'\n'+pay[w.start].name+' pay came '+dm(pay[w.start].start):''))+'">'+
          '<span class="wh-col"><span class="stk-v">'+esc(K(v))+'</span><span class="stk-b'+(cut?' cut':'')+(v/lim<0.12?' thin':'')+'" style="height:'+Math.min(100,v/lim*100).toFixed(1)+'%">'+stackHTML(c)+'</span></span><span class="wh-x">'+(pay[w.start]?'<i class="wk-pay"></i>':'')+d.d+(pr?'':'<small>'+MON[d.m]+'</small>')+'</span></button>';
      }).join('')+'</div></div>'+(P.cat==null?legend():'')+
      '<div class="legend sm"><span><i class="wk-dash"></i>Middle week, '+esc(fmt(r10(mid)))+'</span><span><i class="wk-pay"></i>Payday that week</span>'+(L0.some(function(w){return val(w)>lim;})?'<span>A pointed top is a week too tall to draw to scale</span>':'')+'</div>',
      {tools:(P.cat!=null?'<button type="button" class="btn sm" data-wk-allcat>All categories</button>':'')+seg('n',[[8,'8'],[16,'16'],[99,'All']],st.n,'Weeks shown')});
  }
  // every category in every week shown: the numbers behind the columns
  function table(){
    var L0=W.slice(-Math.min(st.n,16)).slice().reverse(),t={};
    L0.forEach(function(w){Object.keys(w.cat).forEach(function(k){t[k]=(t[k]||0)+w.cat[k];});});
    var keys=Object.keys(t).filter(function(k){return t[k]>0;}).sort(function(a,b){return t[b]-t[a];}),sum=Brain.sum(keys,function(k){return t[k];});
    if(!keys.length) return '';
    var v=[];keys.forEach(function(k){L0.forEach(function(w){if(w.cat[k]>0) v.push(w.cat[k]);});});v.sort(function(a,b){return a-b;});
    var cuts=[0.2,0.4,0.6,0.8].map(function(p){return v[Math.floor(p*v.length)];}),bin=function(x){return x>0?1+cuts.filter(function(c){return x>=c;}).length:0;};
    return ui.pnl('wk-table','Where, week by week','newest first \u00b7 brighter is more',
      '<div class="wt-s"><table class="wt"><thead><tr><th>Category</th>'+L0.map(function(w){return '<th'+(w.start===P.week?' class="on"':'')+'><button type="button" data-wk-go="'+w.start+'" aria-label="'+esc(span(w))+'">'+Brain.ymd(w.start).d+'<small>'+MON[Brain.ymd(w.start).m]+'</small></button></th>';}).join('')+'<th>Share</th></tr></thead><tbody>'+
      keys.map(function(k){return '<tr><th><button type="button" data-wk-only="'+esc(k)+'"'+(P.cat===k?' class="on"':'')+'><i class="sw '+ui.cls(ui.cat(k))+'"></i>'+esc(ui.cat(k))+'</button></th>'+L0.map(function(w){var x=w.cat[k]||0;return '<td class="q'+bin(x)+'" data-tip="'+esc(ui.cat(k)+'\n'+span(w)+'\n'+(x?fmt(x):'Nothing'))+'">'+(x>0?esc(K(x)):'')+'</td>';}).join('')+'<td class="sh">'+pc(t[k],sum)+'</td></tr>';}).join('')+
      '<tr class="tt"><th>Total</th>'+L0.map(function(w){return '<td>'+esc(K(w.total))+'</td>';}).join('')+'<td></td></tr></tbody></table></div>');
  }

  // ---------------------------------------------------------------- patterns
  function movers(i,U){
    var w=W[i],keys={};if(!U.n) return '';
    Object.keys(w.item).forEach(function(k){keys[k]=1;});
    W.slice(Math.max(0,i-8),i).forEach(function(x){Object.keys(x.item).forEach(function(k){keys[k]=1;});});
    var D=Object.keys(keys).map(function(k){var v=w.item[k]?w.item[k].v:0,u=U.item(k);return {k:k,v:v,u:u,d:v-u};}).filter(function(x){return Math.abs(x.d)>=100;});
    var up=D.filter(function(x){return x.d>0;}).sort(function(a,b){return b.d-a.d;}).slice(0,5),dn=D.filter(function(x){return x.d<0;}).sort(function(a,b){return a.d-b.d;}).slice(0,5);
    if(!up.length&&!dn.length) return '';
    var li=function(x){return '<li><span>'+esc(x.k)+' <small>'+(x.u<10?'usually none':x.v<10?'none, usually '+esc(fmt(r10(x.u))):esc(fmt(x.v))+', usually '+esc(fmt(r10(x.u))))+'</small></span><b>'+(x.d>0?'+':'\u2212')+esc(fmt(r10(Math.abs(x.d))))+'</b></li>';};
    return ui.pnl('wk-move','What was different',gone(w)<7?'against a usual week by this day':'against a usual week','<div class="in-two">'+(up.length?'<div><div class="ins-sec">More than usual</div><ul class="td-tx flat">'+up.map(li).join('')+'</ul></div>':'')+(dn.length?'<div><div class="ins-sec">Less than usual</div><ul class="td-tx flat">'+dn.map(li).join('')+'</ul></div>':'')+'</div>');
  }
  function bars(items,hi){
    var mx=Math.max.apply(null,items.map(function(x){return x.v;}).concat([1]));
    return '<ul class="hb">'+items.map(function(x,j){return '<li data-tip="'+esc(x.tip)+'"><span>'+esc(x.l)+'</span><div><i'+(j===hi?'':' class="lo"')+' style="width:'+(x.v/mx*100).toFixed(1)+'%"></i></div><b>'+esc(fmt(r10(x.v)))+'</b></li>';}).join('')+'</ul>';
  }
  function weekday(){
    var E=Brain.weekly(M.all,M.cyc,M.today,st.dow,'day').filter(function(w){return !w.open&&!w.part;}).slice(-12);
    if(E.length<4) return '';
    var it=[0,1,2,3,4,5,6].map(function(d){
      var tx=[].concat.apply([],E.map(function(w){return w.tx.filter(function(t){return t.day-w.start===d;});})),wd=Brain.ymd(E[0].start+d).w,v=Brain.sum(tx,function(t){return t.amt;})/E.length;
      return {l:WD[wd],f:WDF[wd],v:v,tip:WDF[wd]+'\n'+fmt(r10(v))+' on average\nMostly '+topItems(tx)};
    }),hi=it.reduce(function(a,x,j){return x.v>it[a].v?j:a;},0),lo=it.reduce(function(a,x,j){return x.v<it[a].v?j:a;},0);
    return ui.pnl('wk-wday','Your weekdays','everyday spending, average of '+E.length+' weeks','<p class="ins-say">'+it[hi].f+'s cost you most, '+(it[lo].v>=1?(it[hi].v/it[lo].v).toFixed(1)+' times a '+it[lo].f:'and '+it[lo].f+'s nothing')+'.</p>'+bars(it,hi));
  }
  function topItems(tx){var o={};tx.forEach(function(t){var k=Brain.itemName(t);o[k]=(o[k]||0)+t.amt;});return Object.keys(o).sort(function(a,b){return o[b]-o[a];}).slice(0,3).join(', ')||'nothing';}
  function sincePay(){
    var S=Brain.sincePayday(M.cyc,W);if(S.length<3) return '';
    var name=['First week','Second','Third','Fourth','After that'],it=S.map(function(x){return {l:name[x.k],v:x.day,tip:name[x.k]+' after payday\n'+fmt(r10(x.day))+' a day on average'};}),hi=it.reduce(function(a,x,j){return x.v>it[a].v?j:a;},0);
    var rest=S.slice(1),r=Brain.sum(rest,function(x){return x.day*x.days;})/Brain.sum(rest,function(x){return x.days;}),tot=Brain.sum(S,function(x){return x.day*x.days;});
    return ui.pnl('wk-pay','Weeks after payday','a day, over '+(M.cyc.length-1)+' full cycles',(S[0].day>r?'<p class="ins-say">The first week after pay costs '+(S[0].day/r).toFixed(1)+' times as much a day as the rest, and takes '+pc(S[0].day*S[0].days,tot)+' of the money.</p>':'')+bars(it,hi)+
      (st.lens==='all'?'<p class="mini">Bills, fees and groceries fall here too. Switch to Everyday only to see your own habits.</p>':''));
  }

  function render(){
    var i=pickWeek(),w=W[i],n=gone(w),U=Brain.usualWeek(W,i,8,n);
    if(P.day!=null&&P.day>=n) P.day=null;
    return '<div class="stack wk">'+bar(i)+'<div class="two"><div>'+hero(i,U)+days(i,U)+'</div><div>'+where(i,U)+movers(i,U)+'</div></div>'+history(i)+table()+
      '<div class="two"><div>'+sincePay()+'</div><div>'+weekday()+'</div></div>'+(W.lost?'<p class="mini">'+entries(W.lost)+' without a date inside your record left out. Insights lists rows with a wrong year.</p>':'')+'</div>';
  }
  function show(el,m,u){
    if(!m.cyc||!m.cyc.length){el.innerHTML='<section class="pnl"><div class="pnl-b"><div class="empty">This needs at least one month in the Tracking tab.</div></div></section>';return;}
    setup(m,u);el.innerHTML=render();
    var s=$('.wh-s',el);if(s){var on=$('.wh-c.on',s);s.scrollLeft=on?on.offsetLeft-s.clientWidth/2:s.scrollWidth;}
  }
  // keeps the scroll of the wide parts when only the pick changes
  function redraw(){
    var el=$('#view'),y=window.scrollY,a=$('.wh-s',el),b=$('.wt-s',el),x1=a?a.scrollLeft:0,x2=b?b.scrollLeft:0;
    var f=document.activeElement,key=f&&f.closest&&f.closest('.wk')?['data-wk-day','data-wk-go','data-wk-cat','data-wk-only','data-wk-step','data-wk-lens','data-wk-n'].map(function(n){return f.hasAttribute(n)?'['+n+'="'+f.getAttribute(n)+'"]':'';}).join(''):'';
    ui.hideTip();setup(M,ui);el.innerHTML=render();
    a=$('.wh-s',el);b=$('.wt-s',el);if(a) a.scrollLeft=x1;if(b) b.scrollLeft=x2;
    if(key){var g=$('.wk '+key);if(g) g.focus({preventScroll:true});}
    window.scrollTo(0,y);
  }

  // the card on the Today tab: this week at a glance
  function card(m,u){
    setup(m,u);var i=W.length-1,w=W[i],n=gone(w),U=Brain.usualWeek(W,i,8,n),mx=Math.max.apply(null,w.day.concat([1]));
    var top=Object.keys(w.cat).filter(function(k){return w.cat[k]>0;}).sort(function(a,b){return w.cat[b]-w.cat[a];}).slice(0,3);
    return ui.pnl('td-week','This week',esc(span(w)),'<a class="wkc" href="#/weeks" data-wk-open><span class="wkc-t"><b>'+esc(fmt(w.total))+'</b><small>'+(U.n?esc(diff(w.total-U.total)):'spent')+'</small></span><span class="wkc-b">'+w.day.map(function(v,d){return '<span><i style="height:'+(Math.max(0,v)/mx*100).toFixed(0)+'%"></i><small>'+WD[Brain.ymd(w.start+d).w].charAt(0)+'</small></span>';}).join('')+'</span></a>'+
      (top.length?'<ul class="wkc-l">'+top.map(function(k){return '<li><i class="sw '+ui.cls(ui.cat(k))+'"></i>'+esc(ui.cat(k))+'<b>'+esc(fmt(w.cat[k]))+'</b><em>'+pc(w.cat[k],w.total)+'</em></li>';}).join('')+'</ul>':'')+
      '<p class="mini"><a href="#/weeks" data-wk-open>See every week and where it went</a></p>');
  }

  function summary(){
    var i=pickWeek(),w=W[i],n=gone(w),U=Brain.usualWeek(W,i,8,n),ks=Object.keys(w.cat).filter(function(k){return w.cat[k]>0;}).sort(function(a,b){return w.cat[b]-w.cat[a];});
    return 'Week '+span(w).replace('\u2013','-')+(w.open&&n<7?' (so far)':'')+': '+fmt(w.total)+(U.n?', '+diff(w.total-U.total):'')+'\n'+ks.map(function(k){return ui.cat(k)+': '+fmt(w.cat[k])+' ('+pc(w.cat[k],w.total)+')';}).join('\n');
  }
  function go(start){P.week=start;P.day=null;P.open={};redraw();}
  document.addEventListener('click',function(e){
    var t=e.target.closest&&e.target.closest('button,a[data-wk-open]'),v;if(!t) return;
    if(t.hasAttribute('data-wk-open')){P.week=null;P.day=null;P.cat=null;return;}
    if(!t.closest('.wk')) return;
    if((v=t.getAttribute('data-wk-step'))){var i=pickWeek()+(+v);if(W[i]) go(W[i].start);return;}
    if((v=t.getAttribute('data-wk-go'))){go(+v);return;}
    if((v=t.getAttribute('data-wk-day'))){P.day=P.day===+v?null:+v;redraw();return;}
    if((v=t.getAttribute('data-wk-cat'))!=null){if(P.cat===v){P.cat=null;P.open[v]=false;}else P.open[v]=!P.open[v];redraw();return;}
    if((v=t.getAttribute('data-wk-only'))!=null){P.cat=P.cat===v?null:v;redraw();return;}
    if(t.hasAttribute('data-wk-allcat')){P.cat=null;redraw();return;}
    if((v=t.getAttribute('data-wk-lens'))){st.lens=v;save();P.cat=null;redraw();return;}
    if((v=t.getAttribute('data-wk-n'))){st.n=+v;save();redraw();return;}
    if(t.hasAttribute('data-wk-copy')){
      var s=summary(),ok=function(){LedgerEditor.toast('Copied this week as text.');};
      if(navigator.clipboard) navigator.clipboard.writeText(s).then(ok,function(){LedgerEditor.toast('This browser did not allow copying.');}); else LedgerEditor.toast('This browser cannot copy from here.');
    }
  });
  document.addEventListener('change',function(e){
    var t=e.target;
    if(t.id==='wk-pick'){t.blur();go(+t.value);return;}
    if(t.id==='wk-dow'){t.blur();var at=P.week;st.dow=+t.value;save();P.week=at==null?null:Math.min(M.today,at+3);P.week=P.week==null?null:Brain.weekStart(P.week,st.dow);P.day=null;redraw();return;}
    if(t.matches&&t.matches('[data-wk-cap]')){
      var k=t.getAttribute('data-wk-cap'),n=Logic.num(t.value);
      if(n>0) st.cap[k]=Math.round(n); else delete st.cap[k];
      save();setTimeout(redraw,0);
    }
  });
  document.addEventListener('keydown',function(e){
    if(e.key==='Enter'&&e.target.matches&&e.target.matches('[data-wk-cap]')) e.target.blur();
  });
  return {show:show,card:card};
})();
