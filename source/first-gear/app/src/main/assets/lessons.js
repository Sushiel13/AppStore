// Lessons. setup(r) builds round r; tick(dt) runs every step; probe is the "slide and see" demo on the intro card.
const LANE=-1.75, frontY=()=>car.y+CAR.front;
const m1=v=>v.toFixed(1)+' m', cmt=v=>v<1?Math.round(v*100)+' cm':m1(v);
// How a person or car ahead looks over this car's bonnet, from the driver's eye
const seeBody=(g,k=1)=>{const h=seenHeight(g)/k;return h<=.03?'You see the whole person, shoes and road included.':h<.45?'The shoes are hidden. You see from the shins up.':h<.85?'You see from the knees or thighs up.':h<1.25?'You see only from the waist up.':'You see only the shoulders and head.'};
const seeCar=g=>{const h=seenHeight(g);return h<=.07?'Rear tyres and a strip of road are visible.':h<.3?'The bottom of the tyres has disappeared.':h<.55?'The tyres are gone. You see the bumper.':h<.74?'The bumper is gone. You see the number plate and lights.':'You see only the upper boot and the glass.'};
function pavementPeople(n,a,b){for(let i=0;i<n;i++)put('person',person(rnd(.92,1.05)),rnd(-6.2,-5),rnd(a,b),{h:rnd(0,6)})}
function mirrorsSeeing(o){const r=[];for(const k of['L','C','R']){const c=mirCam[k];c.updateMatrixWorld();c.updateProjectionMatrix();const inv=c.matrixWorldInverse;inv.copy(c.matrixWorld).invert();let n=0;for(const p of obsPoly(o)){const v=new T.Vector3(p[0],.8,-p[1]).applyMatrix4(inv);if(v.z<0){v.applyMatrix4(c.projectionMatrix);if(Math.abs(v.x)<1)n++}}if(n)r.push(k)}return r}
const mirName={L:'left mirror',C:'centre mirror',R:'right mirror'};
function idm(o,gap,dv,v0){const s=2.5+Math.max(0,o.v*1.3+o.v*dv/4.5),a=1.8*(1-(o.v/Math.max(v0,.1))**4-(s/Math.max(gap,.3))**2);return clamp(a,-7,1.8)}
function drive(o,dt,v0,x=o.x){let gap=1e3,dv=0;for(const q of[...obs,{x:car.x,y:car.y+1.225,l:3.85,v:car.v,w:1.7,kind:'car'}]){if(q===o||q.kind==='kerb'||Math.abs(q.x-o.x)>1.7||q.y<=o.y)continue;const g=q.y-o.y-(q.l+o.l)/2;if(g<gap){gap=g;dv=o.v-(q.v||0)}}o.v=Math.max(0,o.v+idm(o,gap,dv,v0)*dt);o.y+=o.v*dt;o.x+=clamp(x-o.x,-dt,dt)}
const stopped=()=>{still=Math.abs(car.v)<.05?still+1/120:0;return still>.9};let still=0;
const over=lim=>{if(car.v*3.6>lim+4)fault('spd','Too fast here. Keep under '+lim+' km/h.',8)};

const LESSONS=[
{id:'stop',n:'Pedals and stopping',d:'Smooth start, smooth stop, bumper at the line',rounds:2,
 tips:['Use only your right foot: heel on the floor, pivot between brake and accelerator.','Press the brake early and softly, then ease off a little just before the car stops. That removes the jerk.',`The bonnet hides the road just ahead. When a stop line slips under your bonnet you are still about ${m1(BLIND)} away from it, so creep on slowly.`],
 real:'In an empty lot, stop with a line just vanishing under the bonnet. Get out and measure bumper to line. That is your car’s own hidden distance.',
 probe:{l:'Distance from bumper to the white line',a:0,b:12,s:.1,v:5,set(v){car.y=40-CAR.front-v;return`<b>${m1(v)}</b>${v>BLIND?'The line is visible beyond the bonnet.':'The line is hidden by the bonnet. It is still in front of you, not under you.'}`}},
 setup(r){road();L.line=r?48:42;paint(LANE,L.line,3.4,.4);resetCar(LANE,0);L.p=0;pavementPeople(4,10,60);coach('Your foot is off the brake, so the car creeps. Press the accelerator gently and reach 20 km/h.')},
 tick(){const g=L.line-frontY();over(30);if(!L.p&&car.v*3.6>18){L.p=1;coach('Good. Foot off the accelerator. Brake softly and stop with your bumper just before the white line.')}
  if(g<14&&L.p<2){L.p=2;coach('The line will disappear under the bonnet. Keep creeping, then stop.')}
  if(g<-2)return end(20,'You rolled over the line by more than 2 m. Brake earlier and softer.');
  if(L.p&&g<12&&stopped()){const s=g<0?45:g<=1.2?100:g<=2.5?80:g<=4.5?60:35;end(s,g<0?`Your bumper is ${cmt(-g)} past the line.`:`Your bumper is ${cmt(g)} before the line. ${g<=1.2?'Excellent.':g>3.5?'The line was hidden, but you still had room.':'You could creep a little closer.'}`,{p:[car.x,frontY()],q:[car.x,L.line],d:Math.abs(g)})}}},

{id:'cones',n:'Steering and looking ahead',d:'Weave through cones without touching them',rounds:1,
 tips:['Hold the wheel at quarter to three. Feed it smoothly.','Look at the place you want to go, two cones ahead. Your hands follow your eyes. Do not stare at the bonnet.','The rear wheels cut the corner. Pass a cone with your front, wait a moment, then turn.'],
 real:'Place 5 water bottles 10 m apart in an empty ground and weave at walking speed.',
 setup(){road(-7,7,320,{mid:99});L.c=[];for(let i=0;i<6;i++)L.c.push(put('cone',cone(),0,24+i*14));paint(0,112,14,.4);resetCar(-2,0);coach('Pass the first cone on its left side, the next on its right, and keep weaving. Stay under 20 km/h.')},
 tick(){over(25);L.c.forEach((c,i)=>{if(!c.done&&car.y+1.2>c.y){c.done=1;const side=car.x<c.x?0:1;if(side!==i%2)fault('side'+i,'Wrong side of the cone.',12);coach(i<5?`Next cone: pass on its ${i%2?'left':'right'}.`:'Straighten the wheel and drive over the finish line.')}});
  if(frontY()>112)end(100,'Weave finished. Notice how a small, early turn is easier than a big, late one.')}},

{id:'front',n:'Gap to the car in front',d:'Use your bonnet to measure distance',rounds:3,
 tips:[`Stop behind a car when you can just see its rear tyres touching the road. In this car that is about ${m1(BLIND)}, enough to steer out if it breaks down.`,'If its tyres are hidden you are closer than that. If only the number plate shows, you are about 2 m away or less.','On a hill, or behind a bus or truck, leave more. They can roll back.'],
 real:'Ask a friend to stand beside your bumper while you stop behind a parked car. Match what you see with the real gap.',
 probe:{l:'Gap to the car in front',a:.3,b:10,s:.1,v:4.7,set(v){const o=obs.find(o=>o.lead);o.y=car.y+CAR.front+v+o.l/2;syncObs(o);return`<b>${m1(v)}</b>${seeCar(v)}`}},
 setup(r){road();const o=put('car',[()=>carModel(0x2866c4),autoModel,()=>busModel()][r](),LANE,[38,46,52][r],{lead:1});L.o=o;resetCar(LANE,0);coach(['Drive up behind the blue car. Stop when you can just see its rear tyres touching the road.','Now an auto-rickshaw. Same rule: tyres touching the road.','A bus looks bigger, so it feels closer. Trust the tyres, not the size.'][r])},
 tick(){over(35);const n=near(carPoly(car),obsPoly(L.o));if(n.d<14&&stopped()){const e=n.d-BLIND;end(e<-3?35:e<-1.3?65:e<=1.4?100:e<4?75:45,`You left ${m1(n.d)}. ${seeCar(n.d)} ${e<-1.3?'That is too close: you could not steer out.':e<=1.4?'That is the right gap.':'You can come a little closer.'}`,n)}}},

{id:'left',n:'Left side and the kerb',d:'Know where your left wheels are',rounds:2,
 tips:['You sit on the right, so the left side is the hard one to judge.','Look over the middle of the bonnet (the red dot when Guides are on). When the kerb line meets that point, your left wheels are close to the kerb.','Confirm in the left mirror: you should see a thin strip of road between your car and the kerb.'],
 real:'Stick a small piece of tape at the middle of the windscreen’s bottom edge. Park 30 cm from a kerb and note where the kerb meets the bonnet.',
 probe:{l:'Distance from your left wheels to the kerb',a:.05,b:2,s:.05,v:.3,set(v){car.x=-3.5+CAR.half+v;return`<b>${cmt(v)}</b>${v<.15?'Too close. The tyres can scrape.':v<=.45?'Right place to park. The kerb line meets the bonnet close to its middle.':'The kerb line has moved to the left of the bonnet’s middle.'}`}},
 setup(r){road();L.z=[46,42][r];paint(-2.45,L.z+3,2.1,.1,0xf0b400);paint(-2.45,L.z-4,2.1,.1,0xf0b400);if(r)put('car',carModel(0x7b3fa0),-2.35,L.z-17);resetCar(LANE,0);coach(r?'Pass the parked car, then stop close to the kerb between the yellow lines.':'Drift left slowly. Stop between the yellow lines with your left wheels 15 to 45 cm from the kerb.')},
 tick(){over(30);if(car.y>L.z+9)return end(20,'You passed the parking zone. Start moving left earlier.');if(car.y>L.z-7&&stopped()){const n=sides.kerbL,d=n?n.d:9,a=Math.abs(car.h)*57.3;let s=d<.08?55:d<=.5?100:d<=.8?80:d<=1.2?60:35;if(a>4)s-=15;end(s,`Your left side is ${cmt(d)} from the kerb${a>4?`, and the car is ${a.toFixed(0)}° crooked`:' and straight'}. ${d>.5?'Go closer next time: kerb line at the middle of the bonnet.':d<.08?'A little more room saves your tyres.':'Well judged.'}`,n)}}},

{id:'narrow',n:'Right side and narrow gaps',d:'Fit between vehicles with even space',rounds:1,
 tips:['Your right side is easy: you sit next to it. A line on the road by your right wheels meets the bonnet roughly in front of you.','In a narrow gap, keep the right side closer on purpose. If the right is safe and near, the left has room.','Slow to walking speed. Allow for your mirrors, which add about 10 cm on each side.'],
 real:'Drive slowly between two rows of empty boxes, then get out and check both sides.',
 probe:{l:'Move your car sideways in a 2.5 m gap',a:-.35,b:.35,s:.05,v:0,set(v){car.x=v;car.y=20;return`<b>Left ${cmt(.4+v)}, right ${cmt(.4-v)}</b>${Math.abs(v)<.08?'Centred. See how unequal it looks from the right-hand seat.':v<0?'Too far left. It is hard to see from your seat.':'Close on the right. You can see and control this side.'}`}},
 setup(){road(-5,5,320,{mid:99});L.g=[[26,2.5,.0],[50,2.35,-.7],[74,2.2,.6]].map(([y,w,x],i)=>({y,w,x,min:9,a:put('car',[carModel(0x2866c4),autoModel(),carModel(0x1f7a5c)][i],0,y),b:put('car',[autoModel(),carModel(0xf0b400),carModel(0xc8323c)][i],0,y)}));L.g.forEach(g=>{g.a.x=g.x-g.w/2-g.a.w/2;g.b.x=g.x+g.w/2+g.b.w/2;syncObs(g.a);syncObs(g.b)});resetCar(0,0);coach('Three gaps, each narrower than the last. Line up early and go through at walking speed.')},
 tick(){over(15);let res=[];for(const g of L.g){const a=near(carPoly(car),obsPoly(g.a)),b=near(carPoly(car),obsPoly(g.b)),n=a.d<b.d?a:b;if(n.d<g.min){g.min=n.d}if(!g.done&&car.y+CAR.rear>g.y+2){g.done=1;toast(`Tightest side: ${cmt(g.min)}`,g.min>.15);if(g.min<.15)fault('n'+g.y,'Very tight: '+cmt(g.min),12)}res.push(cmt(g.min))}if(car.y>84)end(100,`All three gaps cleared. Your tightest side was ${res.join(', then ')}.`)}},

{id:'people',n:'People around your car',d:'Left, right and in front: read the distance',rounds:1,
 tips:[`In front: if you see a person’s shoes, they are more than about ${m1(BLIND)} from your bumper. Knees up is about 3 m. Waist up is about 1 m or less.`,'At the sides: leave at least 1 m, about one open arm’s length plus a bit. If you cannot, slow to walking speed.','A small child right at your bumper can be nearly hidden. Before moving off a parked car, look around it on foot. A ball on the road means a child is coming.'],
 real:'Sit in the parked car while a friend walks backwards from the bumper. Say “stop” when you see their shoes, then measure.',
 probe:{l:'Distance from your bumper to the person',a:.3,b:9,s:.1,v:3,set(v){obs.filter(o=>o.demo).forEach((o,i)=>{o.y=frontY()+v+.25;syncObs(o)});return`<b>${m1(v)}</b>Adult: ${seeBody(v)} Child: ${seenHeight(v)>.95?'almost completely hidden!':seeBody(v,.6).replace('the whole person','the whole child').toLowerCase()}`}},
 demo(){put('person',person(1,0xd3172b),LANE+.7,8,{demo:1,h:Math.PI});put('person',person(.6,0xf0b400),LANE-.1,8,{demo:1,h:Math.PI})},
 setup(){road();L.min=9;L.k=null;const P=(x,y,o)=>put('person',person(1),x,y,{h:rnd(0,6),...o});P(-3,24);P(-2.9,25);P(1.5,24.5);P(-2.8,46,{walk:.9,h:0});P(-2.9,74);P(.9,76);pavementPeople(8,8,130);put('cone',cone(),-3.1,79);resetCar(LANE,0);paint(LANE,118,3.4,.4);coach('People are standing on both sides. Keep under 20 km/h and leave 1 m on each side.')},
 tick(dt){for(const o of obs)if(o.kind==='person'){if(o.walk){o.y+=o.walk*dt;o.mesh.userData.walk(t*6);syncObs(o)}
   const d=near(carPoly(car),obsPoly(o)).d;if(o!==L.k&&o.x>-3.4){if(d<L.min)L.min=d;if(d<.9&&car.v>2)fault('p'+obs.indexOf(o),`Only ${cmt(d)} from a person at ${Math.round(car.v*3.6)} km/h. Leave 1 m or go slower.`,12)}}
  if(!L.w&&car.y>56){L.w=1;coach('Tight spot ahead: not enough room for 1 m on both sides. Slow to walking speed, under 7 km/h.')}
  over(24);
  if(!L.k&&frontY()>88){const y=frontY()+7+Math.max(3,car.v*1.8);L.k=put('person',person(.62,0xf0b400),-4.6,y,{h:Math.PI/2});L.b=put('ball',new T.Mesh(new T.SphereGeometry(.14,12,10),cm(0xd3172b)),-2.4,y,{w:.28,l:.28});L.b.mesh.position.y=.14;coach('A ball! Stop.')}
  if(L.k&&L.k.x<5){L.b.x+=(L.b.x<4?2.4:0)*dt;syncObs(L.b);const g=near(carPoly(car),obsPoly(L.k)).d;L.kmin=Math.min(L.kmin??9,g);if(g>1.2||car.v>.3||true)L.k.x+=1.7*dt;L.k.mesh.userData.walk(t*11);syncObs(L.k);if(car.v<.1&&!L.ok&&Math.abs(L.k.x)<4){L.ok=1;coach('Good stop. Wait until the child is fully across.')}if(L.k.x>=4.6)coach('Clear. Move on slowly to the white line.')}
  if(frontY()>116){if(L.kmin<2)fault('kid',`You were ${cmt(L.kmin)} from the child. Brake sooner.`,20);end(100,`Closest you came to anyone at the side: ${cmt(L.min)}. Closest to the child: ${cmt(L.kmin)}.`)}}},

{id:'mirrors',n:'Reading the mirrors',d:'Who is behind you, and on which side?',rounds:1,
 tips:['Centre mirror: what is behind, at its true size. Check it first and before every brake.','Side mirrors are curved. Things look smaller and further away than they are. Compare with the centre mirror.','Between the mirror and the corner of your eye is the blind spot. Turn your head for one second: the Look buttons do that here.'],
 real:'Set side mirrors so a thin slice of your own car shows at the inner edge and the horizon sits in the middle.',
 probe:{l:'A car in the next lane, moving up beside you',a:-28,b:4,s:.5,v:-18,set(v){const o=obs.find(o=>o.demo);o.y=car.y+1.2+v;syncObs(o);const s=mirrorsSeeing(o),g=-v-3.85;return`<b>${g>0?m1(g)+' behind you':v<2.5?'Beside you':'Passing you'}</b>${s.length?'Visible in the '+s.map(k=>mirName[k]).join(' and ')+'.':v>1.5?'Out of the mirrors. You see it directly through the window.':'Blind spot! No mirror shows it. Only turning your head will.'}`}},
 demo(){put('car',carModel(0xd3172b),1.75,0,{demo:1})},
 setup(){road(-7,7,320,{mid:99});for(const x of[-3.5,0,3.5])dashes(x,-40,150);resetCar(LANE,30,0,0,'N');car.hold=1;L.i=-1;L.good=0;L.q=[[[1,-14]],[[-1,-11],[0,-9]],[[1,-9],[-1,-16]],[[1,-.6]],[[-1,-.5],[0,-12]],[[0,-10]]];L.next=()=>{obs.filter(o=>o.q).forEach(o=>{world.remove(o.mesh)});obs=obs.filter(o=>!o.q);if(++L.i>=L.q.length){car.hold=0;return end(Math.round(L.good/L.q.length*100),`${L.good} of ${L.q.length} read correctly.`)}
   const q=L.q[L.i],R=q.some(a=>a[0]===1),Lf=q.some(a=>a[0]===-1);q.forEach(([s,d],i)=>{const mk=[()=>carModel(cloth[(L.i+i)%6]),()=>cyclist(true),autoModel][(L.i+i)%3]();put('car',mk,LANE+s*3.5,car.y+1.2+d,{q:1})});
   const ans=R&&Lf?'Neither':R?'Left':Lf?'Right':'Either';coach(`${L.i+1} of ${L.q.length}. Check all three mirrors, then look left and right. Which side is clear to move into?`);
   ask(['Left','Right','Either','Neither'],a=>{const ok=a===ans;L.good+=ok;const hid=q.some(z=>z[0]&&z[1]>-4);toast(ok?'Correct':`Answer: ${ans.toLowerCase()}.${hid?' One was in the blind spot.':''}`,ok);ask();setTimeout(()=>S==='drive'&&L.id==='mirrors'&&L.next(),ok?900:2300)})};L.next()},tick(){}},

{id:'lane',n:'Changing lanes and overtaking',d:'Mirror, signal, look, move',rounds:1,
 tips:['Order: centre mirror, right mirror, indicator on, quick look over the shoulder, then move gently.','Go only if the vehicle behind in that lane looks small and is not growing. If it fills the side mirror, wait.','Return left when you see the whole vehicle you passed, tyres included, in your centre mirror.'],
 real:'Practise the order aloud with an instructor beside you: “mirror, signal, look, move”.',
 probe:{l:'Car behind in the right lane',a:4,b:40,s:1,v:18,set(v){const o=obs.find(o=>o.demo);o.y=car.y+CAR.rear-v-o.l/2;syncObs(o);return`<b>${v} m behind</b>${v<12?'Fills the mirror. Do not move out.':v<24?'Safe only if it is going no faster than you.':'Small and far. If it is not growing, signal, look and go.'}`}},
 demo(){put('car',carModel(0x2866c4),-1.75,0,{demo:1})},
 setup(){road(-7,7,700,{mid:0});dashes(-3.5,-40,700);paint(.12,300,.12,800);paint(-.12,300,.12,800);resetCar(-5.25,0,0,7);L.bus=put('car',busModel(),-5.25,52,{v:5});L.rt=[-14,-38,-52].map((y,i)=>put('car',[carModel(0x2866c4),cyclist(true),carModel(0xf0b400)][i],-1.75,y,{v:12.5}));L.p=0;L.side=0;L.look=-9;L.ind=0;coach('A slow bus is ahead. Traffic is passing on your right. Let it go, then overtake the bus.')},
 tick(dt){over(50);drive(L.bus,dt,5.5);syncObs(L.bus);for(const o of L.rt){drive(o,dt,13.5);syncObs(o)}
  const right=car.x>-3.5+.1?1:car.x<-3.6?0:L.side,want=L.side?-1:1;if(look.v*want>.4)L.look=t;L.ind=car.ind===want?L.ind+dt:Math.max(0,L.ind-dt*.4);
  if(car.x+(want>0?.85:-.85)>-3.5&&want>0||want<0&&car.x-.85<-3.5){if(L.arm&&!L.chk){L.chk=1;if(L.ind<1.2)fault('i'+want,'Indicator first, for about 3 blinks, then move.',12);if(t-L.look>5)fault('l'+want,'You did not look over your shoulder.',12);
    if(want>0)for(const o of L.rt){const g=car.y+CAR.rear-o.y-o.l/2;if(g>-6&&g<Math.max(6,(o.v-car.v)*3+4))fault('cut','You cut in close. The driver behind had to brake.',25)}else{const g=car.y+CAR.rear-L.bus.y-L.bus.l/2;if(g<5)fault('ret',`You returned with only ${m1(Math.max(0,g))} to the bus.`,20)}}}
  if(L.side?car.x-.85>-3.5:car.x+.85<-3.5)L.arm=1;
  if(right!==L.side){L.side=right;L.chk=0;L.arm=0;L.ind=0;L.look=-9;coach(right?'Pass the bus smoothly. Return left when the whole bus shows in your centre mirror.':car.y>L.bus.y?'':'Back in the left lane.')}
  if(L.side&&car.y+CAR.rear>L.bus.y+3.7&&L.p<1){L.p=1;coach('Past the bus. Centre mirror, left mirror, left signal, look, then return left.')}
  if(!L.side&&car.y>L.bus.y+8&&Math.abs(car.x+5.25)<.8)end(100,'Overtake complete. You are safely back in the left lane.');
  if(car.x>.3)fault('div','You crossed the double centre line.',25);if(car.y>640)end(25,'Out of road. When the right lane is clear, signal and go with confidence.')}},

{id:'follow',n:'Safe distance while moving',d:'The 2-second rule, with sudden braking',rounds:1,
 tips:['When the car ahead passes a tree or pole, say “one thousand one, one thousand two”. If you reach the pole before you finish, you are too close.','Double it to 4 seconds in rain, at night or behind a big vehicle.','Lift off the accelerator as soon as brake lights show. Check your centre mirror as you brake.'],
 real:'Count aloud on every drive until it becomes a habit.',
 probe:{l:'Your speed',a:10,b:80,s:5,v:40,set(v){const g=v/3.6*2,o=obs.find(o=>o.demo);o.y=frontY()+g+1.93;syncObs(o);return`<b>${v} km/h needs ${Math.round(g)} m</b>This is what 2 seconds looks like. About ${Math.round(g/3.85)} car lengths.`}},
 demo(){put('car',carModel(0x2866c4),LANE,30,{demo:1})},
 setup(){road(-3.5,3.5,900);resetCar(LANE,0,0,6);L.o=put('car',carModel(0x2866c4),LANE,22,{v:7});L.in=0;L.all=0;L.tt=0;coach('Follow the blue car. Keep a 2 to 3.5 second gap as it changes speed.')},
 tick(dt){L.tt+=dt;const T0=L.tt,o=L.o,tv=T0<14?10:T0<26?7:T0<40?12.5:T0<43.5?0:T0<48?0:T0<60?9:0;const hard=T0>40&&T0<48;o.v+=clamp(tv-o.v,-(hard?6.5:2.2)*dt,1.8*dt);o.y+=o.v*dt;syncObs(o);o.brake=tv<o.v-.3;const g=o.y-o.l/2-frontY();
  if(T0>6&&car.v>2.5){const s=g/car.v;L.sec=s;L.all+=dt;if(s>=1.7&&s<=4)L.in+=dt;if(s<1)fault('close','Under 1 second. You could not stop in time.',6)}else L.sec=null;
  if(hard&&!L.w){L.w=1;coach('Brake lights!')}if(T0>48&&L.w===1){L.w=2;coach('Gap kept. Follow it away again.')}
  if(T0>66||g>90){const p=L.in/Math.max(1,L.all);end(Math.round(clamp(p*1.25,0,1)*100),`You held a safe gap for ${Math.round(p*100)}% of the moving time.`)}}},

{id:'turn',n:'Left and right turns',d:'Signal, slow, aim for the correct lane',rounds:2,
 tips:['Indicate about 30 m before. Slow to 10–15 km/h before the turn, not in it.','Left turn: start steering when the kerb corner is level with your left mirror. Turning earlier puts the rear wheel on the kerb.','Right turn: go forward until you are near the middle of the junction, give way to oncoming traffic, then turn into the left lane of the new road.'],
 real:'On a quiet junction, stop with the corner at your mirror and look at where it sits in the window. Remember that picture.',
 setup(r){L.r=r;const Y=50,R=4,B=3.5;flat(-90,90,-80,190,-.03,'#b9ad87',.08);flat(-B,B,-80,190,0,'#5d6066');flat(-90,-B,Y-B,Y+B,.002,'#5d6066');flat(B,90,Y-B,Y+B,.002,'#5d6066');flat(-B-R,B+R,Y-B-R,Y+B+R,.001,'#5d6066');
  for(const sx of[-1,1])for(const sy of[-1,1]){const pts=[[sx*B,Y+sy*110],[sx*B,Y+sy*(B+R)]];for(let i=1;i<8;i++){const a=i/8*Math.PI/2;pts.push([sx*(B+R-R*Math.cos(a)),Y+sy*(B+R-R*Math.sin(a))])}pts.push([sx*(B+R),Y+sy*B],[sx*88,Y+sy*B],[sx*88,Y+sy*110]);if(sx*sy>0)pts.reverse();
   const s=new T.Shape(pts.map(p=>new T.Vector2(p[0],p[1])));const e=new T.Mesh(new T.ExtrudeGeometry(s,{depth:.15,bevelEnabled:false}),[cm(0xc4beb2),cm(0xf2f2ee)]);e.rotation.x=-Math.PI/2;e.material=[mat(0xb9ad87),mat(0xf2f2ee)];world.add(e);
   // the kerb corner is concave to the block, so collide with convex pieces
   addObs({kind:'kerb',x:sx*(B+R+42),y:Y+sy*(B+R/2),w:84,l:R});addObs({kind:'kerb',x:sx*(B+44),y:Y+sy*(B+R+50),w:88,l:100});for(let i=0;i<6;i++){const a=(i+.5)/6*Math.PI/2,x=B+R-R*Math.cos(a),y=B+R-R*Math.sin(a);addObs({kind:'kerb',x:sx*(x+(B+R-x)/2),y:Y+sy*(y+(B+R-y)/2),w:B+R-x,l:B+R-y})}}
  dashes(0,-40,Y-8);dashes(0,Y+9,160);for(const s of[-1,1])for(let i=0;i<8;i++)paint(s*(10+i*9),Y,3,.13);
  for(const sx of[-1,1])for(const sy of[-1,1])for(let i=0;i<3;i++)building(sx*(15+i*12),Y+sy*(17+(i%2)*3),10,9,rnd(6,14),0);for(const sx of[-1,1])for(let i=0;i<3;i++)building(sx*14,Y-32-i*18,9,13,rnd(6,14),0);
  resetCar(LANE,0);if(r)L.on=[put('car',carModel(0xc8323c),1.75,95,{v:-8,h:Math.PI}),put('car',autoModel(),1.75,118,{v:-7,h:Math.PI})];L.ind=0;L.c=0;coach(r?'Turn right at the junction. Signal right. Give way to vehicles coming towards you.':'Turn left at the junction. Signal left and slow down early.')},
 tick(dt){const r=L.r,w=r?1:-1;over(40);if(r)for(const o of L.on){const near=toLocal(car,o.x,o.y),bl=Math.abs(car.x-o.x)<2.6&&car.y<o.y&&o.y-car.y<16;o.v+=clamp((bl?0:-8)-o.v,-3*dt,6*dt);o.y+=o.v*dt;syncObs(o);if(bl&&car.x>-.4)fault('give','You turned across an oncoming vehicle. Wait for it to pass.',30)}
  if(car.y<44&&car.ind===w)L.ind+=dt;if(!L.a&&car.y>28){L.a=1;coach(r?'Move up slowly. Wait near the middle if someone is coming, then turn.':'Slow to 10–15 km/h. Start turning when the kerb corner reaches your left mirror.')}
  if(!L.c&&Math.abs(car.h)>.35){L.c=1;if(L.ind<1.5)fault('ind','Signal before the turn, about 30 m early.',15);if(car.v*3.6>20)fault('fast','Too fast in the turn. Brake before you steer.',12)}
  if(Math.abs(car.x)>15){if(Math.sign(car.x)!==w)return end(10,'That was the other direction.');const goal=50+(r?1.75:-1.75),e=Math.abs(car.y+1.2*Math.cos(car.h)-goal);end(e<.9?100:e<1.8?80:50,e<1.8?'You finished in the correct left lane.':'You finished on the wrong side of the new road. Aim for the left lane.')}
  if(car.y>70)end(10,'You missed the turn.')}},

{id:'clutch',n:'Clutch and biting point',d:'Manual car: move off without stalling',rounds:2,clutch:1,
 tips:['Press the clutch fully to select first gear.','Raise it slowly. When the engine note drops and the car wants to move, that is the biting point. Hold your foot still there for two seconds.','Add a little accelerator, then release the clutch the rest of the way. If you let it jump up, the engine stalls.'],
 real:'On flat ground, move the car using only the clutch, no accelerator. Ten times. Your foot will learn the biting point.',
 setup(r){road();resetCar(LANE,0,0,0,'1');L.line=r?16:22;paint(LANE,L.line+CAR.front,3.4,.4);clutchStart();coach(r?'Again, using only the clutch, no accelerator. Reach the white line.':'Slide the clutch up slowly to the green zone and hold it there. Add a little accelerator, then release fully.');L.r=r},
 tick(){if(L.r&&car.thr>.1)fault('gas','This round is clutch only.',8);if(frontY()>L.line+CAR.front)end(100,car.stalls?`You moved off after ${car.stalls} stall${car.stalls>1?'s':''}. Pause longer at the biting point.`:'No stall. You held the biting point well.')}},

{id:'hill',n:'Hill start',d:'Move off uphill without rolling back',rounds:1,clutch:1,
 tips:['Handbrake on, clutch down, first gear.','Accelerator a little, clutch up to the biting point. The bonnet lifts slightly and the engine note drops.','Only now release the handbrake. The car holds or moves up. Then release the clutch slowly.'],
 real:'Practise first on a gentle slope with nobody behind you and an instructor beside you.',
 setup(){road(-3.5,3.5,320,{tilt:.1});car.grade=.8;resetCar(LANE,20,0,0,'1');car.grade=.8;car.hb=true;clutchStart();put('car',carModel(0xc8323c),LANE,12.5);L.o=obs.at(-1);L.y0=car.y;L.roll=0;coach('You are on a slope with a car behind you. Accelerator a little, clutch up to the green zone, then release the handbrake.')},
 tick(){L.roll=Math.max(L.roll,L.y0-car.y);if(L.roll>.4)fault('roll','You are rolling back. Handbrake or brake!',25);if(car.y>L.y0+14)end(100,L.roll<.05?'You did not roll back at all.':`You rolled back ${cmt(L.roll)}.`)}},

{id:'reverse',n:'Reverse parking',d:'Back into a marked bay on your left',rounds:1,
 tips:['Drive past the bay, close and straight. Stop when your rear bumper has just passed the middle of the next car.','Full left lock, reverse slowly. Watch the left mirror: keep a gap to the car beside the bay.','When both mirrors show the bay lines parallel to your car, straighten the wheel and go straight back.'],
 real:'Practise with four cones or bottles before you try it between cars.',
 setup(){road(-9.8,6,120,{mid:99});const B=30;L.B=B;for(let i=-3;i<=4;i++)paint(-7.2,B+1.3+(i-1)*2.6,5,.1);for(const i of[-2,-1,1,2])put('car',carModel(cloth[(i+2)%6]),-6.75,B+i*2.6,{h:i%2?Math.PI/2:-Math.PI/2});L.mark=B+3.8;L.gh=paint(1.5,L.mark+CAR.rear,1.6,.12,0xf0b400);resetCar(0,14);L.p=0;coach('Drive slowly past the empty bay on your left. Stop when your rear bumper is level with the yellow mark.')},
 tick(){const c=toLocal({x:0,y:0,h:0},0,0),deg=(-car.h*57.3);over(12);if(!L.p&&car.y>L.B+2.9&&stopped()){L.p=1;coach('Select R. Turn the wheel fully left, then reverse slowly. Watch the left mirror.')}
  if(L.p===1&&car.gear==='R'&&car.h>1.1){L.p=2;coach('Almost straight. Unwind the wheel as the car lines up with the bay.')}
  const ps=carPoly(car),inn=ps.every(p=>p[0]>-9.75&&p[0]<-4.2&&Math.abs(p[1]-L.B)<1.32),a=Math.abs(car.h*57.3-90);if(L.p===2&&a<6&&car.x<-4.6)coach('Good. Go straight back until the whole car is inside, then stop.');
  if(inn&&stopped())end(a<4?100:85,`Whole car inside the bay, ${a.toFixed(0)}° off straight. Left gap ${cmt(1.3-(car.y-L.B)-.85)}, right gap ${cmt(1.3+(car.y-L.B)-.85)} to the lines.`);
  if(car.y>60)end(10,'You drove past the bays. Stop at the yellow mark.')}},

{id:'parallel',n:'Parallel parking',d:'Slide between two parked cars at the kerb',rounds:1,
 tips:['Stop beside the front car, 60 to 80 cm away, your rear bumper level with its rear or just behind it.','Reverse slowly with full left lock until you are at about 45°: your right mirror shows the front of the car behind.','Straighten until your front left corner clears the front car, then full right lock to swing in. A space 1.5 times your car’s length is enough.'],
 real:'Use two cones for the parked cars first. Go slowly: move the car at walking pace, the wheel fast.',
 setup(){road();const G=30;L.G=G;put('car',carModel(0x2866c4),-2.4,G-1.925);put('car',carModel(0xc8323c),-2.4,G+7.4+1.925);L.mark=G+7.4;paint(1.5,L.mark-.5,1.6,.12,0xf0b400);resetCar(LANE+1.2,8);L.p=0;coach('Pass the space. Stop beside the red car, 60 to 80 cm away, with your rear bumper just behind its rear (yellow mark).')},
 tick(){over(12);const d=car.h*57.3;if(!L.p&&car.y>L.mark-.2&&stopped()){const side=car.x+2.4-1.7;if(car.y>L.mark+.55)coach('A little too far forward. Select R and reverse straight until your rear bumper is at the yellow mark.');else if(side<.5)coach('Too close to the red car. You need 60 to 80 cm. Go back and line up again.');else{L.p=1;coach('Good position. Select R. Full left lock, reverse slowly to about 45°.')}}
  if(L.p===1&&d>43){L.p=2;coach('45°. Straighten the wheel and go back a little, until your front left corner is about to clear the red car.')}
  if(L.p===2&&!L.c&&car.x-3.77*(1-Math.cos(car.h))<-2.12){L.c=1;coach('Clear. Now turn the wheel fully right and keep reversing slowly.')}
  if(L.p===2&&d<9){L.p=3;coach('Straighten the wheel, even out the gaps, and stop.')}
  const ps=carPoly(car),inn=ps.every(p=>p[0]<-.9&&p[1]>L.G&&p[1]<L.G+7.4);if(L.p&&inn&&Math.abs(d)<8&&stopped()){const k=sides.kerbL?.d??9;end(k<.6?100:k<1?85:65,`Parked. ${cmt(k)} from the kerb, ${Math.abs(d).toFixed(0)}° off straight.`,sides.kerbL)}
  if(car.y>70)end(10,'You drove past the space.')}},

{id:'test',n:'City driving test',d:'Everything together, no hints',rounds:1,
 tips:['Six tasks: a narrow street with people, a zebra crossing, a signal with a waiting car, a cyclist to overtake, and parking at the kerb.','Speed limit 40 km/h. Mirrors and signal before every sideways move.','Score 85 or more with Guides off and you are ready to practise these skills with an instructor.'],
 real:'The game trains your eyes. Hands and feet need a real car, a learner’s licence and an instructor beside you.',
 setup(){road(-3.5,3.5,460);put('car',carModel(0x7b3fa0),-2.7,40);put('person',person(),-1.2,43.5,{h:1});put('person',person(),1.9,41,{h:4});pavementPeople(10,10,300);for(let i=0;i<8;i++)paint(-3.1+i*.9,92,.45,3);L.k=put('person',person(1,0xd3172b),-4.8,92,{h:Math.PI/2});L.sig=signal(-4,152);paint(LANE,148,3.4,.4);L.lead=put('car',carModel(0xf0b400),LANE,145);L.cy=put('person',cyclist(),-2.85,190,{v:0,w:.6,l:1.8});L.min=9;for(const y of[330,350])paint(-2.45,y,2.1,.1,0xf0b400);
  resetCar(LANE,0);L.p=0;L.gt=0;L.ind=0;L.look=-9;L.cm=9;coach('Drive on. Speed limit 40. Pass the parked car and the people safely.')},
 tick(dt){over(40);const pc=carPoly(car);if(car.ind===1)L.ind=t;if(look.v>.4)L.look=t;
  for(const o of obs)if(o.kind==='person'&&o!==L.k&&o!==L.cy&&o.x>-3.4){const d=near(pc,obsPoly(o)).d;if(d<.8&&car.v>2.2)fault('p'+o.y,`${cmt(d)} from a person at ${Math.round(car.v*3.6)} km/h.`,12)}
  if(!L.p&&car.y>55){L.p=1;coach('Zebra crossing ahead. Give way to anyone crossing.')}
  if(frontY()>68&&L.k.x<5){L.k.x+=1.35*dt;L.k.mesh.userData.walk(t*8);syncObs(L.k);if(frontY()>90.3&&L.k.x>-3.6&&L.k.x<1.5&&!L.z)fault('zeb','You entered the zebra while someone was crossing.',30)}
  if(L.p===1&&car.y>95){L.p=2;coach('Red signal ahead. Stop behind the yellow car with the correct gap.')}
  if(L.p===2){const g=near(pc,obsPoly(L.lead)).d;if(g<16&&stopped()){L.p=3;if(g<3)fault('gap',`Only ${m1(g)} behind the car. Keep its tyres visible.`,12);else if(g>8)fault('gap',`${m1(g)} gap is too much. Move up.`,6);else toast(`Gap ${m1(g)}. Good.`,1)}}
  if(L.p===3){L.gt+=dt;if(L.gt>3){L.p=4;L.sig.set(2);coach('Green. Follow, then overtake the cyclist with 1.5 m of space. Signal and look first.')}}
  if(L.p>=4){L.lead.v+=clamp(14-L.lead.v,0,2*dt);L.lead.y+=L.lead.v*dt;syncObs(L.lead);if(car.y>150||L.cy.v){L.cy.v=3.6;if(L.cy.y<300){L.cy.y+=3.6*dt;syncObs(L.cy)}}
   const d=near(pc,obsPoly(L.cy)).d;L.cm=Math.min(L.cm,d);if(L.p===4&&car.y+CAR.rear>L.cy.y+2){L.p=5;if(L.cm<1.2)fault('cy',`You passed the cyclist at ${cmt(L.cm)}. Leave 1.5 m.`,15);if(t-L.ind>14)fault('ci','No right signal before overtaking.',8);if(t-L.look>16)fault('cl','No look over the right shoulder before overtaking.',8);coach('Last task: signal left and park close to the kerb between the yellow lines.')}}
  if(L.p<3&&frontY()>149)return end(10,'You crossed a red signal.');
  if(L.p===5&&car.y>322&&stopped()){const k=sides.kerbL?.d??9;if(car.y+CAR.rear<329.5||frontY()>350.5)fault('zone','Outside the parking lines.',10);if(k>.6)fault('kerb',`${cmt(k)} from the kerb is too far.`,10);end(100,`Test finished. You parked ${cmt(k)} from the kerb.`,sides.kerbL)}
  if(car.y>375)end(30,'You passed the parking place.')}}
];

const TRICKS=[
['Before you start',['Seat: press the brake fully and your knee should still be slightly bent. Sit high enough to see over the bonnet.','Centre mirror: frame the whole rear window.','Side mirrors: a thin slice of your own car at the inner edge, horizon in the middle.','Seat belt on. Walk once around the car and look for children, animals and low objects.']],
['Front distance',[`In this game’s hatchback, the road is hidden for about ${m1(BLIND)} ahead of the bumper.`,'Tyres touching the road visible: safe stopping gap. Number plate only: about 2 m or less.','Your own car will differ with seat height and bonnet shape. Measure it once and remember.'],'front'],
['Left and right side',['Kerb line at the middle of the bonnet: left wheels near the kerb.','Right wheels: the line meets the bonnet roughly in front of you.','In tight gaps, keep the right side closer. You can see it.'],'left'],
['People',['Shoes visible: more than a car length away. Waist up: about 1 m or less. Stop.','Leave 1 m beside a walker, 1.5 m beside a cyclist or scooter.','Watch for feet under parked cars. Someone may step out.'],'people'],
['Mirrors',['Check the centre mirror every 8 to 10 seconds, and before you brake, turn or change lanes.','Side mirrors make vehicles look further away than they are.','Mirror, signal, look over the shoulder, move.'],'mirrors'],
['Stopping distance','stop','follow'],
['Junctions in India',['Keep left. Give way to traffic from the right on a roundabout.','Dip the headlights for oncoming vehicles at night.','Do not stop on a zebra crossing. Ambulances and fire engines always go first.'],'turn'],
['If something goes wrong',['Stall: clutch down, brake, restart. No panic.','Skid: off the pedals, look and steer where you want to go.','Tyre burst: hold the wheel firmly, do not brake hard, slow down gently.','Brakes weak: pump the pedal, change down a gear, use the handbrake gradually.']]
];
