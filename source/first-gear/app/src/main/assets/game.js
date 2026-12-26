// Engine: car physics, input, views, HUD, screens.
const $=i=>document.getElementById(i),app=$('app'),stage=$('stage'),panel=$('panel');
let S='menu',L=LESSONS[0],round=0,t=0,score=100,faults=[],totals=[],allFaults=[],cool={},view=0,guides=true,sound=true,usedGuides=true;
const car={x:LANE,y:0,h:0,v:0,delta:0,sw:0,thr:0,brk:0,gear:'D',ind:0,hb:false,grade:0,hold:0,clutch:1,rpm:800,stalls:0};
const look={v:0,to:0},inp={thr:0,brk:0,l:0,r:0,cl:null};let sides={};
let save={};try{save=JSON.parse(localStorage.getItem('firstgear')||'{}')}catch{}
const store=()=>{try{localStorage.setItem('firstgear',JSON.stringify(save))}catch{}};

// ---- renderer, cameras, mirrors
let ren;try{ren=new T.WebGLRenderer({antialias:true,powerPreference:'high-performance'})}catch(e){panel.innerHTML='<h2>3D is switched off</h2><p>This game needs WebGL. Open it in an up-to-date Chrome or Safari with hardware acceleration on.</p>';throw e}
ren.setPixelRatio(Math.min(devicePixelRatio||1,1.75));ren.autoClear=false;stage.prepend(ren.domElement);
const cam=new T.PerspectiveCamera(60,1,.08,420),holder=new T.Group();player.add(holder);
const mirCam={},mirRT={},mirMesh={},hud=new T.Scene(),hudCam=new T.OrthographicCamera(0,1,1,0,-1,1);
for(const [k,x,y,z,yaw,hf] of[['L',-.99,1.9,1.02,-10.5,30],['C',0,1.35,1.34,0,34],['R',.99,1.9,1.02,10.5,30]]){const c=new T.PerspectiveCamera(20,1.6,.05,300);c.position.set(x,z,-y);c.rotation.order='YXZ';c.rotation.y=Math.PI+yaw*Math.PI/180;c.rotation.x=-.045;c.hf=hf;if(k!=='C')c.layers.enable(1);player.add(c);mirCam[k]=c;
 mirRT[k]=new T.WebGLRenderTarget(320,200,{samples:4,type:T.HalfFloatType});const g=new T.PlaneGeometry(1,1),u=g.attributes.uv;for(let i=0;i<u.count;i++)u.setX(i,1-u.getX(i));mirMesh[k]=new T.Mesh(g,new T.MeshBasicMaterial({map:mirRT[k].texture,depthTest:false,fog:false}));hud.add(mirMesh[k])}
let W=1,H=1;function layout(){W=stage.clientWidth;H=stage.clientHeight;if(!W||!H)return;ren.setSize(W,H,false);hudCam.right=W;hudCam.top=H;hudCam.updateProjectionMatrix();for(const k in mirCam){const e=$('m'+k),w=e.offsetWidth,h=e.offsetHeight;if(!w)continue;const m=mirMesh[k];m.scale.set(w-5,h-5,1);m.position.set(e.offsetLeft+w/2,H-e.offsetTop-h/2,0);const c=mirCam[k];c.aspect=w/h;c.fov=2*Math.atan(Math.tan(c.hf*Math.PI/360)/c.aspect)*180/Math.PI;c.updateProjectionMatrix()}}
const ro=new ResizeObserver(layout);ro.observe(stage);
const VIEWS=['Driver view','Outside view','Top view'];let reveal=null,orbit=0,mi=0;
function placeCam(){const a=W/H;cam.layers.set(0);const v=S==='menu'?3:reveal?4:view;
 if(v===0){cam.layers.enable(2);if(cam.parent!==player)player.add(cam);cam.position.set(CAR.eye.x+look.v*.12,CAR.eye.z,-CAR.eye.y);cam.rotation.order='YXZ';const hf=a<1.2?62:80;cam.fov=clamp(2*Math.atan(Math.tan(hf*Math.PI/360)/a)*180/Math.PI,44,74);cam.rotation.set(a<1.2?.13:-.12,-look.v*1.55,0)}
 else{if(cam.parent!==scene)scene.add(cam);cam.layers.enable(1);cam.rotation.order='XYZ';cam.up.set(0,1,0);
  if(v===3){orbit+=.002;const q=orbit*.6+2.55;cam.fov=a<1.4?34:32;cam.position.set(car.x+Math.sin(q)*8.6,2.0,-(car.y+1.2)-Math.cos(q)*8.2);cam.lookAt(car.x,a>1.2?1.15:1.0,-(car.y+1.2))}
  else if(v===1){cam.fov=a<1.2?62:50;const b=6.5;cam.position.set(car.x-Math.sin(car.h)*b,4.2,-(car.y-Math.cos(car.h)*b));cam.lookAt(car.x+Math.sin(car.h)*5,.4,-(car.y+Math.cos(car.h)*5))}
  else{cam.fov=40;let cx=car.x+Math.sin(car.h)*2,cy=car.y+Math.cos(car.h)*2,span=15;if(reveal?.p){cx=(cx+reveal.q[0])/2;cy=(cy+reveal.q[1])/2;span=Math.max(9,reveal.d+7)}else if(reveal)span=13;const hgt=span/2/Math.tan(cam.fov*Math.PI/360)/Math.min(1,a);cam.up.set(0,0,-1);cam.position.set(cx,hgt,-cy+(reveal?hgt*.35:.01));cam.lookAt(cx,0,-cy)}}
 cam.aspect=a;cam.updateProjectionMatrix()}
function draw(){if(!W||S==='tricks')return;player.position.set(car.x,0,-car.y);player.rotation.y=-car.h;placeCam();
 const showM=(S==='drive'||S==='brief');if(showM){const k=['L','C','R'][mi++%3];if(!document.hidden){ribbons.forEach(r=>r.wasV=r.visible);ribbons.forEach(r=>r.visible=false);const f=[k];if(S==='brief'||mi<4)f.push(...['L','C','R'].filter(z=>z!==k));for(const z of f){ren.setRenderTarget(mirRT[z]);ren.clear();ren.render(scene,mirCam[z])}ren.setRenderTarget(null);ribbons.forEach(r=>r.visible=r.wasV)}}
 ren.clear();ren.render(scene,cam);if(showM){ren.clearDepth();const bg=scene.background;ren.render(hud,hudCam)}
 const tp=$('tape');if(reveal?.p&&S==='result'){const mx=(reveal.p[0]+reveal.q[0])/2,my=(reveal.p[1]+reveal.q[1])/2;tapeLine.visible=true;tapeLine.position.set(mx,.25,-my);tapeLine.scale.x=Math.max(.02,reveal.d);tapeLine.rotation.y=Math.atan2(reveal.q[1]-reveal.p[1],reveal.q[0]-reveal.p[0]);const v=new T.Vector3(mx,.25,-my).project(cam);tp.hidden=false;tp.textContent=cmt(reveal.d);tp.style.left=clamp((v.x+1)/2*W+34,50,W-50)+'px';tp.style.top=(1-v.y)/2*H-22+'px'}else{tapeLine.visible=false;tp.hidden=true}}

// ---- sound and voice
let ac,eng,engG;function audio(){if(ac||!sound)return;try{ac=new (window.AudioContext||webkitAudioContext)();eng=ac.createOscillator();eng.type='sawtooth';const f=ac.createBiquadFilter();f.type='lowpass';f.frequency.value=260;engG=ac.createGain();engG.gain.value=0;eng.connect(f);f.connect(engG);engG.connect(ac.destination);eng.start()}catch{}}
function beep(f,d=.08,g=.05){if(!ac||!sound)return;const o=ac.createOscillator(),q=ac.createGain();o.frequency.value=f;q.gain.setValueAtTime(g,ac.currentTime);q.gain.exponentialRampToValueAtTime(.0001,ac.currentTime+d);o.connect(q);q.connect(ac.destination);o.start();o.stop(ac.currentTime+d)}
function voice(s){if(window.Gear){Gear.speak(sound&&s?s:'');return}try{speechSynthesis.cancel();if(!sound||!s)return;const u=new SpeechSynthesisUtterance(s);u.lang='en-IN';u.rate=1.02;speechSynthesis.speak(u)}catch{}}
let said='';function coach(s){if(!s||s===said)return;said=s;$('ctext').textContent=s;if(S==='drive')voice(s)}
function ask(opts,cb){const a=$('ask');a.hidden=!opts;a.replaceChildren();if(opts)for(const o of opts){const b=document.createElement('button');b.textContent=o;b.onclick=()=>cb(o);a.append(b)}}
let tt;function toast(s,good){const e=$('toast');e.textContent=s;e.className='on'+(good?' good':'');clearTimeout(tt);tt=setTimeout(()=>e.className='',2600)}
function fault(k,s,p){if(cool[k]>t)return;const first=!(k in cool);cool[k]=t+6;score-=first?p:p/2;if(!faults.includes(s))faults.push(s);toast(s);beep(220,.25,.09)}

// ---- physics
function resetCar(x,y,h=0,v=0,gear='D'){Object.assign(car,{x,y,h,v,gear,sw:0,delta:0,thr:0,brk:0,ind:0,hb:false,grade:0,hold:0,stalls:0,clutch:1,rpm:800,stall:0});inp.thr=inp.brk=0;look.v=look.to=0}
function clutchStart(){car.clutch=1;car.rpm=800;inp.cl=null}
function step(dt){t+=dt;
 car.thr+=clamp(inp.thr-car.thr,-6*dt,2.2*dt);car.brk+=clamp(inp.brk-car.brk,-7*dt,3*dt);look.v+=(look.to-look.v)*Math.min(1,dt*9);
 const k=inp.r-inp.l;if(k)car.sw=clamp(car.sw+k*dt*(1.5-clamp(Math.abs(car.v)/16,0,.85)),-1,1);else if(!drag&&Math.abs(car.v)>.8){const s=clamp(Math.abs(car.v)*.16,0,1.4)*dt;car.sw-=clamp(car.sw,-s,s)}
 car.delta=Math.sign(car.sw)*CAR.lock*(.4*Math.abs(car.sw)+.6*car.sw*car.sw);
 let a=0;const v=car.v,dir=Math.sign(v);
 if(L.clutch&&S==='drive'){if(inp.cl!=null)car.clutch=clamp(car.clutch+clamp(inp.cl-car.clutch,-6*dt,8*dt),0,1);const e=clamp((.62-car.clutch)/.4,0,1),wr=v/.0024,slip=car.rpm-wr,sat=clamp(slip/160,-1,1);
  if(!car.stall){car.rpm+=dt*(4200*car.thr*(1-car.rpm/5600)+clamp((800-car.rpm)*5,0,850)-.75*Math.max(0,car.rpm-800)-2700*e*sat);a+=3.1*e*sat;if(car.rpm<380){car.stall=1;car.stalls++;fault('stall'+car.stalls,'Stalled. The clutch came up too fast.',10);beep(90,.4,.15);coach('Stalled. Press the clutch fully down to restart.')}}
  else if(car.clutch>.95){car.stall=0;car.rpm=800;coach('Engine running. Raise the clutch slowly to the green zone and hold.')}else if(e>.2)a-=dir*2;
 }else if(car.gear!=='N'&&!car.hold){const s=car.gear==='R'?-1:1,mx=s>0?17:3,sp=v*s;a+=s*(3*car.thr*clamp(1-sp/mx,0,1)*(s<0?.6:1));if(car.brk<.05&&sp<1.4)a+=s*.7*clamp(1.5-sp,0,1)}
 a-=car.grade+v*.045+dir*.12*Math.min(1,Math.abs(v)*3);const B=car.brk*8+(car.hb?6:0);
 if(B>0){if(Math.abs(v)<.12&&Math.abs(a)<B){car.v=0;a=0}else{const nv=v+a*dt,d=B*dt;car.v=Math.abs(nv)<d?0:nv-Math.sign(nv)*d;a=0}}
 car.v+=a*dt;if(car.hold)car.v=0;
 car.x+=car.v*Math.sin(car.h)*dt;car.y+=car.v*Math.cos(car.h)*dt;car.h+=car.v*Math.tan(car.delta)/CAR.base*dt;
 if(car.ind&&Math.abs(car.delta)>.12)car.indT=1;else if(car.indT&&Math.abs(car.delta)<.02){car.ind=0;car.indT=0}
 contacts()}
function contacts(){const A=carPoly(car);sides={};for(const o of obs){if(o.gone||(o.kind!=='kerb'&&Math.hypot(o.x-car.x,o.y-car.y)>24))continue;const n=near(A,obsPoly(o));
  if(o.kind==='kerb'){if(n.d<=0){fault('kerb','You touched the kerb.',12);car.v*=.97}const l=toLocal(car,...n.q);if(l[0]<-.8&&l[1]>-1&&l[1]<3.4&&(!sides.kerbL||n.d<sides.kerbL.d))sides.kerbL=n;if(l[0]>.8&&l[1]>-1&&l[1]<3.4&&(!sides.kerbR||n.d<sides.kerbR.d))sides.kerbR=n;continue}
  if(n.d<=0&&S==='drive'){if(o.kind==='cone'){o.gone=1;o.mesh.rotation.z=1.5;o.mesh.position.y=.15;fault('cone'+o.y,'You hit a cone.',15);continue}if(o.kind==='ball')continue;car.v=0;beep(70,.5,.25);score=0;faults.push(o.kind==='person'?'You touched a person. In real life this must never happen, so stop when unsure.':'You touched another vehicle.');return end(0,o.kind==='person'?'Stop early whenever you lose sight of someone near the car.':'Slow down, use the mirrors, and stop when you are not sure of the gap.')}
  const [lx,ly]=toLocal(car,...n.q),s=ly>=CAR.front-.02&&Math.abs(lx)<1.05?'F':ly<=CAR.rear+.02&&Math.abs(lx)<1.05?'B':lx<0?'L':'R';if(!sides[s]||n.d<sides[s].d)sides[s]=n}}

// ---- HUD
function hudTick(){$('kmh').textContent=Math.round(Math.abs(car.v)*3.6);$('wg').setAttribute('transform',`rotate(${car.sw*300})`);$('wheel').setAttribute('aria-valuenow',Math.round(car.sw*100));$('pA').firstChild.style.height=car.thr*100+'%';$('pB').firstChild.style.height=car.brk*100+'%';
 const bl=(t*1.5%1)<.5;if(car.ind&&bl!==hudTick.b)beep(bl?1100:800,.03,.04);hudTick.b=bl;$('iL').classList.toggle('on',car.ind<0&&bl);$('iR').classList.toggle('on',car.ind>0&&bl);$('hb').setAttribute('aria-pressed',car.hb);
 document.querySelectorAll('[data-g]').forEach(b=>b.setAttribute('aria-pressed',b.dataset.g===car.gear));
 const g=(id,n,max,r,y,lab)=>{const e=$(id),on=guides&&L.id!=='mirrors'&&n&&n.d<max;e.hidden=!on;if(on){e.textContent=lab+cmt(n.d);e.className='gap'+(n.d<r?' r':n.d<y?' y':'')}};const mn=(a,b)=>!a?b:!b?a:a.d<b.d?a:b;
 if(L.id==='follow'&&guides&&L.sec!=null){const e=$('gF');e.hidden=false;e.textContent=Math.min(9.9,L.sec).toFixed(1)+' s';e.className='gap'+(L.sec<1.4?' r':L.sec<2?' y':'')}else g('gF',sides.F,20,1,3,'Front ');g('gL',mn(sides.L,sides.kerbL),2.5,.2,.6,'');g('gR',mn(sides.R,sides.kerbR),2.5,.2,.6,'');g('gB',sides.B,8,.6,1.5,'Behind ');
 if(L.clutch){const c=$('clutch');c.children[1].style.height=car.clutch*100+'%';const u=c.children[0];u.hidden=!guides;u.style.bottom='34%';u.style.height='17%';$('clv').textContent=car.stall?'Stalled':car.clutch>.65?'Pressed':car.clutch>.28?'Biting':'Released'}
 if(eng&&ac){const r=L.clutch?car.rpm:750+Math.abs(car.v)%6*260+car.thr*900;eng.frequency.setTargetAtTime(r/22,ac.currentTime,.06);engG.gain.setTargetAtTime(S==='drive'&&sound&&!car.stall?.035+.03*car.thr:0,ac.currentTime,.1)}}

// ---- controls
let drag=null;{const w=$('wheel'),ang=e=>{const r=w.getBoundingClientRect();return Math.atan2(e.clientY-r.top-r.height/2,e.clientX-r.left-r.width/2)*57.2958};
 w.onpointerdown=e=>{w.setPointerCapture(e.pointerId);drag={a:ang(e)}};w.onpointermove=e=>{if(!drag)return;const a=ang(e);let d=a-drag.a;d-=360*Math.round(d/360);drag.a=a;car.sw=clamp(car.sw+d/300*1.25,-1,1)};w.onpointerup=w.onpointercancel=()=>drag=null;
 for(const [id,k] of[['pA','thr'],['pB','brk']]){const p=$(id),f=e=>{const r=p.getBoundingClientRect();inp[k]=clamp(1.15-(e.clientY-r.top)/r.height,.22,1)};p.onpointerdown=e=>{p.setPointerCapture(e.pointerId);p.on=1;f(e)};p.onpointermove=e=>p.on&&f(e);p.onpointerup=p.onpointercancel=()=>{p.on=0;inp[k]=0}}
 const c=$('clutch'),f=e=>{const r=c.getBoundingClientRect();inp.cl=clamp(1-(e.clientY-r.top)/r.height,0,1)};c.onpointerdown=e=>{c.setPointerCapture(e.pointerId);c.on=1;f(e)};c.onpointermove=e=>c.on&&f(e);c.onpointerup=c.onpointercancel=()=>c.on=0;
 for(const [id,v] of[['lkL',-1],['lkR',1]]){const b=$(id);b.onpointerdown=e=>{b.setPointerCapture(e.pointerId);look.to=v};b.onpointerup=b.onpointercancel=()=>look.to=0}
 const gear=g=>{if(L.clutch||car.hold)return;if(Math.abs(car.v)>.4&&g!=='N'){toast('Stop fully before changing direction.');return}car.gear=g};document.querySelectorAll('[data-g]').forEach(b=>b.onclick=()=>gear(b.dataset.g));
 const ind=v=>{car.ind=car.ind===v?0:v;car.indT=0};$('iL').onclick=()=>ind(-1);$('iR').onclick=()=>ind(1);$('hb').onclick=()=>car.hb=!car.hb;
 const guide=()=>{guides=!guides;if(guides)usedGuides=true;$('bGuide').setAttribute('aria-pressed',guides);toast(guides?'Guides on':'Guides off: judge it yourself',1)};$('bGuide').onclick=guide;
 const cv=()=>{view=(view+1)%3;$('bCam').textContent=VIEWS[view];if(view)usedGuides=true};$('bCam').onclick=cv;
 $('bSnd').onclick=e=>{sound=!sound;$('bSnd').setAttribute('aria-pressed',sound);if(!sound)voice('');else{audio();voice(said)}};$('bExit').onclick=menu;
 const K={ArrowUp:['thr',.8],w:['thr',.8],ArrowDown:['brk',.6],s:['brk',.6],' ':['brk',1],ArrowLeft:['l',1],a:['l',1],ArrowRight:['r',1],d:['r',1]};
 addEventListener('keydown',e=>{if(S!=='drive')return;const k=e.key.length===1?e.key.toLowerCase():e.key;if(K[k]){inp[K[k][0]]=K[k][1];e.preventDefault()}else if(e.repeat)return;else if(k==='q')ind(-1);else if(k==='e')ind(1);else if(k==='z')look.to=-1;else if(k==='x')look.to=1;else if(k==='c')cv();else if(k==='g')guide();else if(k==='r')gear('R');else if(k==='f')gear('D');else if(k==='h')car.hb=!car.hb;else if(k==='j')inp.cl=1;else if(k==='k')inp.cl=clamp(car.clutch-.06,0,1)});
 addEventListener('keyup',e=>{const k=e.key.length===1?e.key.toLowerCase():e.key;if(K[k])inp[K[k][0]]=0;if(k==='z'||k==='x')look.to=0});
 const rel=()=>{inp.thr=inp.brk=inp.l=inp.r=0;look.to=0;drag=null};addEventListener('blur',rel);addEventListener('contextmenu',e=>e.preventDefault())}

// ---- screens
const stars=s=>s>=85?3:s>=65?2:s>=40?1:0,starH=n=>`<span class="st" aria-label="${n} of 3 stars"><i>${'★'.repeat(n)}</i>${'★'.repeat(3-n)}</span>`;
function go(s){if(S==='drive')note('left drive top='+topSpeed.v.toFixed(1));topSpeed.v=0;S=s;app.dataset.s=s;reveal=null;panel.scrollTop=0;$('title').hidden=s!=='menu';$('toast').className='';layout();if(s!=='drive')voice('');if(window.Gear)setTimeout(()=>{note('size '+Math.round(innerWidth*devicePixelRatio)+'x'+Math.round(innerHeight*devicePixelRatio));if(S==='menu')noteAt('lesson1',document.querySelector('.les'));if(S==='brief')noteAt('start',$('st'));if(S==='drive')noteAt('accel',$('pA'));note('screen '+S)},700)}
function menu(){clearWorld();L=LESSONS[0];road();pavementPeople(6,10,50);put('car',carModel(0x2866c4),1.75,34,{h:Math.PI});put('car',autoModel(),LANE,17);resetCar(LANE,8);setRibbons(false);ask();go('menu');
 const got=LESSONS.reduce((a,l)=>a+(save[l.id]||0),0);panel.innerHTML=`<h2>Learn to judge a real car</h2><p>Driver’s seat on the right, traffic on the left. ${got?`You have ${got} of ${LESSONS.length*3} stars.`:'Start at lesson 1.'}</p><button class="go pl" id="toT">All driving tricks on one page</button><div style="margin-top:12px">${LESSONS.map((l,i)=>`<button class="les" data-i="${i}"><b>${i+1}</b><span><strong>${l.n}</strong><small>${l.d}</small></span>${starH(save[l.id]||0)}</button>`).join('')}</div><p style="margin-top:16px;color:var(--mute);font-size:14px">This trains your eyes and habits. It does not replace an instructor. On the road you need a learner’s licence, L-plates and a licensed driver beside you.</p>`;
 panel.querySelectorAll('.les').forEach(b=>b.onclick=()=>brief(+b.dataset.i));$('toT').onclick=tricks}
function brief(i){L=LESSONS[i];round=0;totals=[];allFaults=[];view=0;$('bCam').textContent=VIEWS[0];clearWorld();cool={};said='';
 if(L.demo){L.id==='people'||L.id==='follow'?road():(road(-7,7,320,{mid:0}),dashes(-3.5,-40,200));resetCar(L.id==='mirrors'||L.id==='people'||L.id==='follow'?LANE:-5.25,20);L.demo()}else L.setup(0);
 if(L.id==='left')car.y=20;car.v=0;ask();go('brief');dot.visible=true;
 panel.innerHTML=`<h2>${i+1}. ${L.n}</h2>${L.probe?`<div class="probe"><label for="pr">${L.probe.l}</label><input id="pr" type="range" min="${L.probe.a}" max="${L.probe.b}" step="${L.probe.s}" value="${L.probe.v}"><output id="po"></output></div>`:''}<ul>${L.tips.map(x=>`<li>${x}</li>`).join('')}</ul><button class="go" id="st">Start driving</button><button class="go pl" id="bk">All lessons</button>`;
 if(L.probe){const p=$('pr'),f=()=>{$('po').innerHTML=L.probe.set(+p.value);};player.updateMatrixWorld(true);p.oninput=f;f()}
 $('st').onclick=()=>{audio();ac?.resume?.();start()};$('bk').onclick=menu}
function start(){clearWorld();for(const k of['p','k','o','a','c','w','ok','kmin','chk','sec','z','cy'])delete L[k];faults=[];cool={};score=100;t=0;still=0;usedGuides=guides||view>0;said='';ask();go('drive');L.setup(round);const cl=!!L.clutch;$('wheel').hidden=cl;$('clutch').hidden=!cl;$('hb').hidden=!cl;$('gears').hidden=cl;contacts()}
function end(s,text,pair){if(S!=='drive')return;const pts=Math.round(clamp(s-(100-Math.max(0,score)),0,100)),crash=s===0;totals.push(pts);allFaults.push(...faults);const last=round>=(L.rounds||1)-1;
 let av=Math.round(totals.reduce((a,b)=>a+b,0)/totals.length),capped=usedGuides&&av>=85,st=capped?2:stars(av);if(last){if(st>(save[L.id]||0)){save[L.id]=st;store()}}
 setRibbons(false);ask();go('result');reveal=pair||{};beep(pts>=65?880:300,.2,.08);voice(text);const i=LESSONS.indexOf(L),nx=LESSONS[i+1];
 panel.innerHTML=`<div style="display:flex;gap:16px;align-items:center"><span class="score">${pts}</span>${last?starH(st).replace('class="st"','class="st big"'):`<strong>Round ${round+1} of ${L.rounds}</strong>`}</div><p style="font-weight:600;margin-top:6px">${text}</p>${faults.length?`<h3>Fix these</h3><ul>${[...new Set(faults)].map(f=>`<li>${f}</li>`).join('')}</ul>`:''}${last&&capped?'<p>Third star: repeat it in driver view with Guides off, like a real car.</p>':''}
 ${last?(nx&&st?`<button class="go" id="nx">Next: ${nx.n}</button>`:''):'<button class="go" id="nr">Next round</button>'}<button class="go ${last&&nx&&st?'pl':last?'':'pl'}" id="re">${last?'Drive it again':'Repeat this round'}</button>${last&&capped?'<button class="go alt" id="ng">Try with Guides off</button>':''}<button class="go pl" id="bk">All lessons</button>${last?`<div class="real"><strong>Try it in a real car</strong><p>${L.real}</p></div>`:''}`;
 $('bk').onclick=menu;if($('nx'))$('nx').onclick=()=>brief(i+1);if($('nr'))$('nr').onclick=()=>{round++;start()};const again=()=>{if(last){round=0;totals=[]}else totals.pop();start()};$('re').onclick=again;if($('ng'))$('ng').onclick=()=>{guides=false;view=0;$('bCam').textContent=VIEWS[0];$('bGuide').setAttribute('aria-pressed',false);again()}}
function tricks(){go('tricks');const D=[30,50,80].map(k=>[k,k/3.6,(k/3.6)**2/13]);panel.innerHTML=`<h2>Driving tricks</h2>${TRICKS.map(([h,b,id])=>`<h3>${h}</h3>${b==='stop'?`<p>Dry road, about 1 second to react. Yellow is reaction, red is braking.</p>${D.map(([k,a,c])=>`<div class="stop">${k} km/h<span><i style="width:${a/64*100}%"></i><u style="width:${c/64*100}%"></u></span>${Math.round(a+c)} m</div>`).join('')}<p>On a wet road, braking distance can double.</p>`:`<ul>${b.map(x=>`<li>${x}</li>`).join('')}</ul>`}${id?`<button class="go pl" style="max-width:240px" data-l="${id}">Practise this</button>`:''}`).join('')}<button class="go" id="bk">All lessons</button>`;
 panel.querySelectorAll('[data-l]').forEach(b=>b.onclick=()=>brief(LESSONS.findIndex(l=>l.id===b.dataset.l)));$('bk').onclick=menu}

// ---- Android app: back key, pausing, and notes for the emulator test
const topSpeed={v:0};let paused=false;
function note(s){if(window.Gear)Gear.log(s)}
function noteAt(k,e){if(!window.Gear||!e)return;const r=e.getBoundingClientRect(),d=devicePixelRatio;note(k+'@'+Math.round((r.left+r.width/2)*d)+','+Math.round((r.top+Math.min(r.height/2,40))*d))}
window.goBack=()=>{if(S==='menu')return false;menu();return true};
window.appPause=p=>{paused=p;inp.thr=inp.brk=inp.l=inp.r=0;look.to=0;drag=null;for(const i of['pA','pB','clutch'])$(i).on=0;if(ac)p?ac.suspend():ac.resume()};
document.addEventListener('visibilitychange',()=>appPause(document.hidden));

// ---- loop
let last=performance.now(),acc=0;function frame(now){requestAnimationFrame(frame);const d=Math.min(.05,(now-last)/1000);last=now;if(window.PAUSE||paused)return;tickFrame(d);draw()}
function tickFrame(d){if(S==='drive'){acc+=d;while(acc>=1/120&&S==='drive'){acc-=1/120;step(1/120);if(S==='drive')L.tick(1/120)}topSpeed.v=Math.max(topSpeed.v,car.v*3.6);hudTick();dot.visible=guides;setRibbons(guides&&S==='drive'&&view<2&&!L.clutch&&!car.hold,car,car.delta,car.gear==='R')}else if(eng&&ac)engG.gain.setTargetAtTime(0,ac.currentTime,.1)}
menu();layout();requestAnimationFrame(frame);
