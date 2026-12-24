/* Pure helpers for the Today and Insights workspaces: reading typed quick entries, entries you
   repeat, days with nothing logged, money lent, home costs, price changes and rows worth tidying.
   No drawing and no network here, so everything can be tested with plain rows. */
var Brain=(function(){
  var DAY=Logic.DAY,MON=Logic.MON;
  function low(s){return String(s==null?'':s).trim().toLowerCase();}
  function median(a){if(!a.length) return 0;a=a.slice().sort(function(x,y){return x-y;});var m=a.length>>1;return a.length%2?a[m]:(a[m-1]+a[m])/2;}
  function sum(a,f){return a.reduce(function(s,x){return s+(f?f(x):x);},0);}
  function ymd(day){var d=new Date(day*DAY);return {y:d.getUTCFullYear(),m:d.getUTCMonth(),d:d.getUTCDate(),w:d.getUTCDay()};}
  function num(y,m,d){return Math.round(Date.UTC(y,m,d)/DAY);}
  function isSpend(t){return t.cat!=='savings'&&t.cat!=='influx'&&t.cat!=='transfer';}

  // ------------------------------------------------------------ quick entries
  var WDAY={sun:0,sunday:0,mon:1,monday:1,tue:2,tues:2,tuesday:2,wed:3,wednesday:3,thu:4,thur:4,thurs:4,thursday:4,fri:5,friday:5,sat:6,saturday:6};
  var MODE={cash:'Cash',sadapay:'Sadapay',sada:'Sadapay',abl:'ABL',bank:'ABL'};
  function mon3(s){var i=MON.map(low).indexOf(low(s).slice(0,3));return i>=0&&/^(jan|feb|mar|apr|may|june?|july?|aug|sept?|oct|nov|dec|january|february|march|april|august|september|october|november|december)$/.test(low(s))?i:-1;}
  // the latest such date that is not in the future
  function lastDate(d,m,today){
    var t=ymd(today),n=num(t.y,m,d);
    if(ymd(n).d!==d) return null;
    return n>today?num(t.y-1,m,d):n;
  }
  /* A date at tokens[i]: today, yesterday, a weekday, 22/12 or 22 dec. Returns {day, n tokens used}. */
  function dateAt(tok,i,today){
    var a=low(tok[i]).replace(/[:.,]$/,''),b=low(tok[i+1]).replace(/[:.,]$/,''),m;
    if(a==='today') return {day:today,n:1};
    if(a==='yesterday'||a==='yday') return {day:today-1,n:1};
    if(WDAY[a]!=null){var back=(ymd(today).w-WDAY[a]+7)%7;return {day:today-back,n:1};}
    if((m=/^(\d{1,2})\/(\d{1,2})(?:\/(\d{2}|\d{4}))?$/.exec(a))&&+m[2]>=1&&+m[2]<=12&&+m[1]>=1&&+m[1]<=31){
      if(m[3]){var y=+m[3]<100?2000+ +m[3]:+m[3],n=num(y,+m[2]-1,+m[1]);return ymd(n).d===+m[1]&&n<=today?{day:n,n:1}:null;}
      var x=lastDate(+m[1],+m[2]-1,today);return x==null?null:{day:x,n:1};
    }
    if((m=/^(\d{1,2})([a-z]{3,9})?$/.exec(a))){
      var mo=m[2]?mon3(m[2]):mon3(b);
      if(mo>=0&&+m[1]>=1&&+m[1]<=31){var z=lastDate(+m[1],mo,today);return z==null?null:{day:z,n:m[2]?1:2};}
    }
    return null;
  }
  function amount(s){
    var m=/^([+-]?)(?:rs\.?)?(\d[\d,]*(?:\.\d+)?)(k?)$/i.exec(String(s||''));
    if(!m) return null;
    var n=parseFloat(m[2].replace(/,/g,''))*(m[3]?1000:1);
    return isFinite(n)&&n>0?{v:Math.round(n),plus:m[1]==='+',k:!!m[3]}:null;
  }
  /* Split typed text into lines. New lines and ; always split; a comma splits only when what follows has
     its own amount, so "lunch 500 roti, salad" stays one entry. */
  function splitText(text){
    var out=[];
    String(text||'').split(/[\n;]+/).forEach(function(line){
      var cur='';
      line.split(/,\s+/).forEach(function(p,i){
        if(i&&/[a-z]/i.test(p)&&p.split(/\s+/).some(amount)&&cur.split(/\s+/).some(amount)){out.push(cur);cur=p;}
        else cur=i?cur+', '+p:p;
      });
      out.push(cur);
    });
    return out.map(function(s){return s.trim();}).filter(Boolean);
  }
  /* "lunch 670 chaat+shaami cash yesterday #food" -> an entry. The words before the amount name it, a payment
     word sets the account, a date word the date, #word the category, and the rest describes it.
     look: {by: name -> {cat, mode}, exact: 'name|desc' -> {cat, mode}, guess(name) -> category, cats: [values]} */
  function parseLine(line,day,today,look){
    var tok=line.split(/\s+/).filter(Boolean),e={line:line,day:day,cat:null,mode:null,desc:'',name:'',amt:0,err:null};
    var typed=false,rest=[];
    for(var i=0;i<tok.length;){
      var d=dateAt(tok,i,today);
      // "3 may ..." is a date, but a number that is really the amount never has a month after it
      if(d&&!typed){e.day=d.day;typed=true;i+=d.n;continue;}
      if(/^#./.test(tok[i])){
        var w=low(tok[i].slice(1)),c=(look.cats||[]).filter(function(x){return low(x).replace(/[^a-z]/g,'').indexOf(w.replace(/[^a-z]/g,''))===0;})[0];
        if(c) e.cat=c; else e.err='No category starts with "'+w+'"';
        i++;continue;
      }
      rest.push(tok[i]);i++;
    }
    if(!rest.length) return typed&&!e.err?{dateOnly:true,day:e.day,line:line}:e.err?e:null;
    // a lone dash ends the amount: "transfer 100 - 5k cashout"
    var dash=-1;rest.forEach(function(x,j){if(dash<0&&/^[-\u2013]$/.test(x)&&rest.slice(0,j).some(amount)) dash=j;});
    if(dash>=0) rest.splice(dash,1); else dash=rest.length;
    // the amount: the biggest of the first run of numbers, so "office transport 2 10000" keeps its 2 in the name
    var s=-1;for(i=0;i<rest.length;i++) if(amount(rest[i])){s=i;break;}
    if(s<0){e.name=rest.join(' ');e.err='No amount';return e;}
    var f=s;while(f+1<dash&&amount(rest[f+1])) f++;
    var at=s;for(i=s;i<=f;i++) if(amount(rest[i]).v>amount(rest[at]).v) at=i;
    var a=amount(rest[at]),name=rest.slice(0,at),after=rest.slice(at+1);
    if(!name.length&&after.length){name=[after.shift()];if(/^(from|to|for)$/i.test(name[0])&&after.length) name.push(after.shift());}
    var mi=-1;after.forEach(function(x,j){if(mi<0&&MODE[low(x)]) mi=j;});
    if(mi>=0){e.mode=MODE[low(after[mi])];after.splice(mi,1);}
    e.name=name.join(' ');e.desc=after.join(' ');e.amt=a.plus?-a.v:a.v;
    if(!e.name){e.err='No name';return e;}
    var k=low(e.name),h=(look.exact||{})[k+'|'+low(e.desc)]||(look.by||{})[k];
    if(!e.cat) e.cat=a.plus?'influx':h&&h.cat&&h.cat!=='influx'?h.cat:(look.guess?look.guess(k+' '+low(e.desc)):null);
    if(e.cat==='influx'&&e.amt>0) e.amt=-e.amt;
    if(!e.mode) e.mode=h&&h.mode&&/^(Cash|Sadapay|ABL)$/.test(h.mode)?h.mode:'Sadapay';
    if(!e.cat&&!e.err) e.err='Pick a category';
    return e;
  }
  // every typed line, in order; a line that is only a date sets the date of the lines after it
  function parseText(text,today,look){
    var day=today,out=[];
    splitText(text).forEach(function(l){
      var e=parseLine(l,day,today,look);
      if(!e) return;
      if(e.dateOnly){day=e.day;return;}
      out.push(e);
    });
    return out;
  }
  // what was used last for each name, and for each name with its description
  function lookup(all){
    var by={},ex={};
    all.forEach(function(t){var k=low(t.name);if(!k) return;var v={cat:t.cat,mode:t.mode};by[k]=v;ex[k+'|'+low(t.desc)]=v;});
    return {by:by,exact:ex};
  }

  /* Entries you repeat, most useful first: how often lately (halving every 3 weeks), leaning towards what
     fits the time of day. Each has the amount you last paid for it. */
  function frequents(all,today,hour,max){
    var g={};
    all.forEach(function(t){
      if(t.day==null||t.day>today||today-t.day>60||!(t.amt>0)||t.cat==='savings'||t.cat==='influx'||t.cat==='untracked') return;
      if(Logic.subKey(t)) return;
      var k=low(t.name)+'|'+low(t.desc),e=g[k]||(g[k]={name:t.name.trim(),desc:t.desc.trim(),n:0,s:0,last:-1});
      e.n++;e.s+=Math.pow(0.5,(today-t.day)/21);
      if(t.day>=e.last){e.last=t.day;e.amt=t.amt;e.mode=t.mode;e.cat=t.cat;}
    });
    return Object.keys(g).map(function(k){return g[k];}).filter(function(e){return e.n>=2;}).map(function(e){
      var s=low(e.name+' '+e.desc),f=1;
      if(hour<12) f=/breakfast|home to office/.test(s)?3:/dinner|to home/.test(s)?0.4:1;
      else if(hour<17) f=/lunch/.test(s)?2.5:/breakfast|home to office/.test(s)?0.4:1;
      else f=/dinner|to home/.test(s)?2.5:/breakfast|home to office/.test(s)?0.3:1;
      e.rank=e.s*f;return e;
    }).sort(function(a,b){return b.rank-a.rank;}).slice(0,max||8);
  }
  // a frequent entry, or a bill, as a line you could have typed
  function asLine(e,amt){
    var n=amt==null?e.amt:amt,d=e.desc||'';
    return e.name+' '+Math.round(n).toLocaleString('en-US')+(d?(amount(d.split(/\s+/)[0])?' - ':' ')+d:'');
  }
  // the last n days, each with what was logged
  function lastDays(all,today,n){
    var by={};all.forEach(function(t){if(t.day!=null){var e=by[t.day]||(by[t.day]={n:0,v:0});e.n++;if(isSpend(t)&&t.amt>0) e.v+=t.amt;}});
    var out=[];for(var d=today-n+1;d<=today;d++) out.push({day:d,n:by[d]?by[d].n:0,v:by[d]?by[d].v:0,today:d===today});
    return out;
  }

  // ------------------------------------------------------------ payday
  /* When the next pay could land, from the day of the month your past cycles started. */
  function paydayRange(cyc){
    var starts=cyc.slice(-8).map(function(c){return c.start;});
    if(starts.length<3) return null;
    var doms=starts.map(function(s){return ymd(s).d;}).sort(function(a,b){return a-b;});
    var s=ymd(cyc[cyc.length-1].start),mk=function(d){return num(s.y,s.m+1,d);};
    return {early:mk(doms[0]),mid:mk(Math.round(median(doms))),late:mk(doms[doms.length-1]),n:doms.length};
  }

  /* What an ordinary day costs from this far into a cycle, over the last few full ones. The first days after
     payday run much higher than the rest, so an average over the whole cycle would overstate the days left.
     Bills, fees, groceries, loans and single buys of 10,000 or more are left out. */
  function lateDaily(cyc,from,n){
    var v=0,d=0,used=0;
    for(var i=Math.max(0,cyc.length-1-(n||4));i<cyc.length-1;i++){
      var c=cyc[i],end=cyc[i+1].start,s=Math.min(c.start+from,end-7);
      c.tx.forEach(function(t){if(t.day>=s&&t.day<end&&everyday(t)) v+=t.amt;});
      d+=end-s;used++;
    }
    return used?{day:v/d,n:used}:null;
  }
  function everyday(t){
    return isSpend(t)&&t.amt>0&&t.amt<10000&&t.day!=null&&!/^(loaned|transport|renovation|family\/home|bills & subscriptions)$/.test(t.cat)&&!Logic.subKey(t)&&!/groceries/i.test(t.name);
  }

  // ------------------------------------------------------------ people
  var STOP='to for from a an the of my me by in on at with and it i loan loaned loans money lent advance pay paid back payment next last month requested needed need asked quick ask gas top up some given gave returned return treat transport fix his her him please urgent recieved received taken week friendly small halfway test cash sadapay abl misc'.split(' ');
  function words(s){return low(s).replace(/['’]s\b/g,'').split(/[^a-z]+/).filter(function(w){return w.length>2&&STOP.indexOf(w)<0;});}
  /* Who you lent to, from rows in the loaned category. The name is the word in the row that turns up most
     over all loans. Money that came back is an influx row with that name in it; a repayment
     can only bring a balance down to zero, since what was lent before the sheet began is not in it. */
  function people(all,settled){
    var n={};settled=settled||{};
    var loans=all.filter(function(t){return t.cat==='loaned'&&t.amt>0;});
    loans.forEach(function(t){words(t.name+' '+t.desc).forEach(function(w){n[w]=(n[w]||0)+1;});});
    var P={};
    function of(t){var w=words(t.name+' '+t.desc).filter(function(x){return n[x];}).sort(function(a,b){return n[b]-n[a];});return w[0]||null;}
    all.forEach(function(t){
      var who;
      if(t.cat==='loaned'&&t.amt>0) who=of(t)||'someone';
      else if(t.cat==='influx'&&t.amt<0){who=of(t);if(!who||!P[who]) return;}
      else return;
      if(settled[who]!=null&&(t.day==null||t.day<=settled[who])) return;
      var p=P[who]||(P[who]={key:who,name:who.charAt(0).toUpperCase()+who.slice(1),given:0,back:0,bal:0,n:0,rows:[],last:null});
      if(t.amt>0){p.given+=t.amt;p.bal+=t.amt;p.n++;}
      else{var r=Math.min(p.bal,-t.amt);p.back+=r;p.bal-=r;if(!r) return;}
      p.rows.push(t);if(t.day!=null) p.last=t.day;
    });
    return Object.keys(P).map(function(k){return P[k];}).sort(function(a,b){return b.n-a.n;});
  }
  /* A running account with the person who also drives you: everything paid to them (transport fees and loans)
     against their fee for each period from the 15th to the 14th, the one we are in included. */
  function driverAccount(all,key,fee,from,today){
    var re=new RegExp('\\b'+key+'\\b','i'),per=[],y=ymd(from).y,m=ymd(from).m;
    for(var s=num(y,m,15);s<=today;m++,s=num(y,m,15)) per.push({start:s,end:num(y,m+1,15)-1,label:MON[ymd(s).m],fares:0,loans:0,back:0,rows:[]});
    all.forEach(function(t){
      if(t.day==null||t.day<from) return;
      var p=per.filter(function(x){return t.day>=x.start&&t.day<=x.end;})[0];if(!p) return;
      var s=t.name+' '+t.desc;
      if(t.cat==='transport'&&t.amt>0&&(/\btransport\b/i.test(t.name)||re.test(s))) p.fares+=t.amt;
      else if(t.cat==='loaned'&&re.test(s)) p.loans+=t.amt;
      else if((t.cat==='influx'||t.cat==='transfer')&&t.amt<0&&re.test(s)) p.back-=t.amt;
      else return;
      p.rows.push(t);
    });
    var run=0;per.forEach(function(p){p.fee=fee;p.net=p.fares+p.loans-p.back-fee;run+=p.net;p.run=run;});
    return {per:per,paid:sum(per,function(p){return p.fares+p.loans-p.back;}),fares:sum(per,function(p){return p.fares;}),loans:sum(per,function(p){return p.loans;}),
      back:sum(per,function(p){return p.back;}),fees:per.length*fee,over:run};
  }

  // ------------------------------------------------------------ home costs
  var HOME_RE=/\b(mama|amma|ammi|mom|mother|milk|generator|petrol|geyser|batteries|furniture)\b/i;
  function homeOf(t){
    if(t.cat==='savings'||t.cat==='transfer'||t.cat==='loaned') return null;
    var s=t.name+' '+t.desc;
    if(/groceries/i.test(t.name)&&t.amt>0) return 'groceries';
    if(!(t.cat==='family/home'||t.cat==='renovation'||HOME_RE.test(s))) return null;
    return Math.abs(t.amt)>=10000?'big':'small';
  }
  function homeCosts(cyc){
    return cyc.map(function(c){
      var o={name:c.name,label:c.label,groceries:0,small:0,big:0,rows:[]};
      c.tx.forEach(function(t){var k=homeOf(t);if(!k) return;o[k]+=t.amt;o.rows.push(t);});
      o.total=o.groceries+o.small+o.big;return o;
    });
  }

  // ------------------------------------------------------------ habits
  // clothes, gadgets, outings and toiletries bought in the first few days after payday
  function splurge(cyc,days){
    return cyc.map(function(c){
      var l=c.tx.filter(function(t){return /^(shopping|fun|toiletries)$/.test(t.cat)&&t.amt>0&&t.day!=null;}),early=l.filter(function(t){return t.day-c.start<days;});
      return {name:c.name,label:c.label,total:sum(l,function(t){return t.amt;}),early:sum(early,function(t){return t.amt;}),rows:early,open:c.open};
    });
  }
  /* What one of something costs you, cycle by cycle (the middle price), for the things you buy most, with
     what they come to in a year at the pace of the last three full cycles. */
  function prices(cyc,max){
    var by={};
    cyc.forEach(function(c,i){c.tx.forEach(function(t){
      if(!isSpend(t)||!(t.amt>0)||t.cat==='loaned'||t.cat==='untracked') return;
      var k=Logic.subKey(t)||low(t.name).replace(/\s+(i{1,3}|iv|v|\d+)$/,'');
      if(k==='subscription') return;
      var e=by[k]||(by[k]={key:k,name:k,n:0,per:cyc.map(function(){return [];})});
      e.n++;e.per[i].push(t.amt);
    });});
    var last=cyc.length-1,full=cyc.slice(Math.max(0,last-3),last),span=full.length?cyc[last].start-full[0].start:0;
    return Object.keys(by).map(function(k){
      var e=by[k];e.med=e.per.map(median);
      e.year=span?sum(e.per.slice(Math.max(0,last-3),last),function(a){return sum(a);})/span*365:0;
      var early=[].concat.apply([],e.per.slice(0,3)),late=[].concat.apply([],e.per.slice(-3));
      e.was=median(early);e.now=median(late);e.ne=early.length;e.nl=late.length;
      // buying in many small lots before and one big one now is not a price change
      e.change=e.ne>=4&&e.nl>=4&&e.was&&e.nl<=e.ne*2&&e.ne<=e.nl*2?e.now/e.was-1:null;
      return e;
    }).filter(function(e){return e.year>0&&e.n>=4;}).sort(function(a,b){return b.year-a.year;}).slice(0,max||8);
  }
  // single buys of 10,000 or more that are not part of the usual month
  function oneOffs(cyc){
    var out=[];
    cyc.forEach(function(c){c.tx.forEach(function(t){
      if(!isSpend(t)||t.amt<10000||t.cat==='loaned'||t.cat==='transport'||/groceries/i.test(t.name)) return;
      out.push({t:t,cycle:c.name});
    });});
    return out.sort(function(a,b){return b.t.amt-a.t.amt;});
  }
  /* Purchases that came back: a money-in row for the same amount and name as an earlier expense,
     or borrowed money you paid back (the loan first, the same amount out within 60 days). */
  function refunds(all){
    var out=[],used={};
    all.forEach(function(t){
      if(t.cat!=='influx'||!(t.amt<0)||t.day==null||t.amt>-500) return;
      var a=-t.amt,m=all.filter(function(x){return isSpend(x)&&x.cat!=='loaned'&&!used[x.row]&&x.amt===a&&x.day!=null&&Math.abs(x.day-t.day)<=60;});
      var hit=m.filter(function(x){return low(x.name)===low(t.name)&&x.day<=t.day;})[0],kind='refund';
      if(!hit){hit=m.filter(function(x){return x.day>=t.day&&/\b(return|returned|paid back|pay back|to friend)\b/i.test(x.name+' '+x.desc);})[0];kind='repaid';}
      if(hit){used[hit.row]=1;out.push({kind:kind,out:hit,in:t,amt:a});}
    });
    return out;
  }

  /* Each cycle's recorded spending split into money that only passed through (bought and refunded, borrowed and
     paid back), single buys of 10,000 or more, and the rest: what a normal month costs. */
  function normal(cyc,all){
    var pass={},ones={};
    refunds(all).forEach(function(r){pass[r.out.row]=r.amt;});
    oneOffs(cyc).forEach(function(o){if(!pass[o.t.row]) ones[o.t.row]=o.t.amt;});
    return cyc.map(function(c,i){
      var o={name:c.name,label:c.label,open:c.open,days:(i<cyc.length-1?cyc[i+1].start:c.end+1)-c.start,spent:0,pass:0,once:0,untracked:0,blank:0};
      var seen={};
      c.tx.forEach(function(t){
        if(t.day!=null) seen[t.day]=1;
        if(!isSpend(t)) return;
        o.spent+=t.amt;o.pass+=pass[t.row]||0;o.once+=ones[t.row]||0;
        if(t.cat==='untracked') o.untracked+=t.amt;
      });
      for(var d=c.start;d<c.start+o.days;d++) if(!seen[d]) o.blank++;
      o.rest=o.spent-o.pass-o.once;return o;
    });
  }

  // ------------------------------------------------------------ weeks
  // the first day of the week a day is in; dow is the weekday weeks start on (1 = Monday)
  function weekStart(day,dow){return day-((ymd(day).w-dow+7)%7);}
  /* Spending cut into whole weeks from the first cycle to today. lens 'all' is everything recorded as spent;
     'day' keeps what you decide week to week: no bills, fees, groceries, loans, single buys of 10,000 or more,
     or money that came straight back. Rows dated outside the cycles (a mistyped year) are left out and counted. */
  function weekly(all,cyc,today,dow,lens){
    var from=cyc[0].start,pass={},out=[],by={},lost=0;
    if(lens==='day') refunds(all).forEach(function(r){pass[r.out.row]=1;});
    for(var s=weekStart(from,dow);s<=today;s+=7){var w={start:s,end:s+6,open:s+6>=today,part:s<from,tx:[],total:0,day:[0,0,0,0,0,0,0],cat:{},item:{},seen:{}};out.push(w);by[s]=w;}
    all.forEach(function(t){
      if(t.day==null||t.day<from||t.day>today){if(isSpend(t)) lost++;return;}
      var w=by[weekStart(t.day,dow)];w.seen[t.day-w.start]=1;
      if(!isSpend(t)||(lens==='day'&&(!everyday(t)||pass[t.row]))) return;
      w.tx.push(t);w.total+=t.amt;w.day[t.day-w.start]+=t.amt;w.cat[t.cat]=(w.cat[t.cat]||0)+t.amt;
      var k=itemName(t),e=w.item[k]||(w.item[k]={key:k,v:0,n:0,cat:t.cat});e.v+=t.amt;e.n++;
    });
    out.lost=lost;return out;
  }
  // "laundry II" and "office transport 2" are the same thing as "laundry" and "office transport"
  function itemName(t){return low(t.name).replace(/\s+(i{1,3}|iv|v|\d+)$/,'')||'?';}
  /* The usual week: the middle value over up to n full weeks before week i, so one week with a generator in it
     does not set the bar. days cuts each of them at the same weekday, to compare a week that is still running. */
  function usualWeek(W,i,n,days){
    var P=[];for(var j=i-1;j>=0&&P.length<n;j--) if(!W[j].part) P.push(W[j]);
    var d=days==null?7:days,cut=P.map(function(w){
      if(d>=7) return w;
      var c={total:0,cat:{},item:{},day:w.day};
      w.tx.forEach(function(t){if(t.day-w.start>=d) return;c.total+=t.amt;c.cat[t.cat]=(c.cat[t.cat]||0)+t.amt;var k=itemName(t);c.item[k]=c.item[k]||{v:0};c.item[k].v+=t.amt;});
      return c;
    });
    return {n:P.length,total:median(cut.map(function(w){return w.total;})),
      cat:function(k){return median(cut.map(function(w){return w.cat[k]||0;}));},
      item:function(k){return median(cut.map(function(w){return w.item[k]?w.item[k].v:0;}));},
      // what the days after this point usually add
      rest:median(P.map(function(w){return sum(w.day.slice(d));})),
      day:[0,1,2,3,4,5,6].map(function(x){return median(P.map(function(w){return w.day[x];}));})};
  }
  // average a day in the 1st, 2nd... week after payday, over the full cycles
  function sincePayday(cyc,W){
    var tx=[].concat.apply([],W.map(function(w){return w.tx;})),out=[];
    for(var k=0;k<5;k++){
      var v=0,d=0;
      for(var i=0;i<cyc.length-1;i++){
        var a=cyc[i].start+k*7,b=k===4?cyc[i+1].start:Math.min(a+7,cyc[i+1].start);
        if(b<=a) continue;
        d+=b-a;tx.forEach(function(t){if(t.day>=a&&t.day<b) v+=t.amt;});
      }
      out.push({k:k,day:d?v/d:0,days:d});
    }
    return out.filter(function(x){return x.days>=7;});
  }

  // ------------------------------------------------------------ rows worth tidying
  function lev(a,b){
    var d=[];for(var j=0;j<=b.length;j++) d.push(j);
    for(var i=1;i<=a.length;i++){var pr=d[0];d[0]=i;for(j=1;j<=b.length;j++){var t=d[j];d[j]=Math.min(d[j]+1,d[j-1]+1,pr+(a.charAt(i-1)===b.charAt(j-1)?0:1));pr=t;}}
    return d[b.length];
  }
  var TAIL=/(\s+(?:i{1,3}|iv|v|vi|\d+))$/i;
  /* Each: {id, kind, row, title, why, fix?: {col, from, to}}. from is the cell as it is now. */
  function tidy(rows,all,cyc){
    var out=[],cell=function(r,c){return String(((rows[r-1]||[])[c])==null?'':rows[r-1][c]).trim();};
    // a date far from the month it sits in, that fits with another year
    cyc.forEach(function(c){c.tx.forEach(function(t){
      if(t.day==null||Math.abs(t.day-c.start)<90) return;
      var d=ymd(t.day),y=[ymd(c.start).y,ymd(c.end).y].filter(function(y){var n=num(y,d.m,d.d);return n>=c.start-5&&n<=c.end+5;})[0];
      if(!y) return;
      var raw=cell(t.row,3),to=raw.replace(/\d{4}$/,String(y));
      out.push({id:'y'+t.row+raw,kind:'date',row:t.row,title:t.name+' is dated '+raw,why:'Every row around it is from '+y+'.',fix:{col:'D',i:3,from:raw,to:to}});
    });});
    // a name one or two letters away from one you use all the time, in the same category
    var by={};
    all.forEach(function(t){var b=low(t.name).replace(TAIL,'');(by[b]=by[b]||{n:0,rows:[],cat:t.cat}).n++;by[b].rows.push(t);});
    Object.keys(by).forEach(function(a){
      if(a.length<6||by[a].n>2) return;
      var best=Object.keys(by).filter(function(b){return b!==a&&by[b].n>=5&&by[b].cat===by[a].cat&&b.charAt(0)===a.charAt(0)&&lev(a,b)<=(a.length>8?2:1);}).sort(function(x,y){return by[y].n-by[x].n;})[0];
      if(!best) return;
      by[a].rows.forEach(function(t){
        var raw=cell(t.row,0),tail=(TAIL.exec(raw)||[''])[0];
        out.push({id:'n'+t.row+raw,kind:'name',row:t.row,title:'"'+raw+'" looks like "'+best+tail+'"',why:'You wrote '+best+' '+by[best].n+' times. Different spellings split its history.',fix:{col:'A',i:0,from:raw,to:best+tail}});
      });
    });
    // a known bill in some other category
    all.forEach(function(t){
      if(!(t.amt>0)||!Logic.subKey(t)||t.cat==='bills & subscriptions'||t.cat==='food') return;
      var raw=cell(t.row,5);
      out.push({id:'c'+t.row+raw,kind:'cat',row:t.row,title:t.name+' ('+Math.round(t.amt).toLocaleString('en-US')+') is under '+raw,why:'Your other rows for this bill are under Bills & subscriptions.',fix:{col:'F',i:5,from:raw,to:'Bills & subscriptions'}});
    });
    // the same row twice
    var seen={};
    all.forEach(function(t){
      if(t.day==null||Math.abs(t.amt)<200) return;
      var k=[low(t.name),low(t.desc),t.amt,t.day,t.mode].join('|');
      if(seen[k]) out.push({id:'d'+t.row+k,kind:'dup',row:t.row,title:t.name+' '+Math.round(t.amt).toLocaleString('en-US')+' is there twice',why:'Rows '+seen[k]+' and '+t.row+' are identical. Delete one if it was a slip.'});
      else seen[k]=t.row;
    });
    return out.sort(function(a,b){return b.row-a.row;});
  }

  return {weekStart:weekStart,weekly:weekly,usualWeek:usualWeek,sincePayday:sincePayday,itemName:itemName,parseText:parseText,parseLine:parseLine,splitText:splitText,lookup:lookup,frequents:frequents,lastDays:lastDays,paydayRange:paydayRange,
    people:people,driverAccount:driverAccount,homeCosts:homeCosts,splurge:splurge,prices:prices,oneOffs:oneOffs,refunds:refunds,normal:normal,lateDaily:lateDaily,everyday:everyday,asLine:asLine,tidy:tidy,median:median,sum:sum,ymd:ymd,num:num,isSpend:isSpend,low:low};
})();
