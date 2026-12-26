// 3D world. Sim axes: x = right, y = forward (metres), h = heading, clockwise. three.js: X=x, Z=-y.
const CAR={front:3.15,rear:-.7,half:.85,base:2.45,lock:33*Math.PI/180,eye:{x:.36,y:1.15,z:1.2},edge:{y:3.05,z:.85}};
const SLOPE=(CAR.eye.z-CAR.edge.z)/(CAR.edge.y-CAR.eye.y);            // steepest sight line over the bonnet
const seenHeight=g=>Math.max(0,CAR.eye.z-SLOPE*(CAR.front-CAR.eye.y+g)); // lowest visible height on something g metres ahead
const BLIND=CAR.eye.z/SLOPE-(CAR.front-CAR.eye.y);                    // hidden road ahead of the bumper
const clamp=(v,a,b)=>Math.min(b,Math.max(a,v)),rnd=(a,b)=>a+Math.random()*(b-a);
const T=THREE,mat=(c,o={})=>new T.MeshLambertMaterial({color:c,...o}),M={};
const cm=c=>M[c]||(M[c]=mat(c));
const box=(w,h,d,m,x=0,y=0,z=0)=>{const b=new T.Mesh(new T.BoxGeometry(w,h,d),typeof m==='object'?m:cm(m));b.position.set(x,y,z);return b};
const scene=new T.Scene();scene.background=new T.Color(0xa9cfe8);scene.fog=new T.Fog(0xc9dde6,90,260);
scene.add(new T.HemisphereLight(0xeaf4ff,0x8d8672,1.55));{const s=new T.DirectionalLight(0xfff1d8,1.9);s.position.set(-40,70,35);scene.add(s)}
let world=new T.Group();scene.add(world);let obs=[];

function canvasTex(w,h,f,rx,ry){const c=document.createElement('canvas');c.width=w;c.height=h;f(c.getContext('2d'));const t=new T.CanvasTexture(c);t.colorSpace=T.SRGBColorSpace;t.wrapS=t.wrapT=T.RepeatWrapping;t.repeat.set(rx,ry);t.anisotropy=4;return t}
const noise=(base,sp)=>g=>{g.fillStyle=base;g.fillRect(0,0,128,128);for(let i=0;i<900;i++){g.fillStyle=`rgba(${Math.random()<.5?'0,0,0':'255,255,255'},${Math.random()*sp})`;g.fillRect(Math.random()*128,Math.random()*128,2,2)}};
function flat(x0,x1,y0,y1,z,base,sp=.14){const w=x1-x0,l=y1-y0,m=new T.Mesh(new T.PlaneGeometry(w,l),new T.MeshLambertMaterial({map:canvasTex(128,128,noise(base,sp),w/4,l/4)}));m.rotation.x=-Math.PI/2;m.position.set((x0+x1)/2,z,-(y0+y1)/2);world.add(m);return m}
function paint(x,y,w,l,c=0xffffff,rot=0,z=.012){const m=new T.Mesh(new T.PlaneGeometry(w,l),new T.MeshBasicMaterial({color:c,polygonOffset:true,polygonOffsetFactor:-2}));m.rotation.set(-Math.PI/2,0,-rot);m.position.set(x,z,-y);world.add(m);return m}
function dashes(x,y0,y1,step=9,len=3){const n=Math.floor((y1-y0)/step),m=new T.InstancedMesh(new T.PlaneGeometry(.13,len),new T.MeshBasicMaterial({color:0xffffff}),n),o=new T.Object3D();for(let i=0;i<n;i++){o.rotation.x=-Math.PI/2;o.position.set(x,.012,-(y0+i*step));o.updateMatrix();m.setMatrixAt(i,o.matrix)}m.frustumCulled=false;world.add(m)}
function outline(x,y,w,l,c=0xffffff){for(const s of[-1,1]){paint(x+s*w/2,y,.1,l,c);paint(x,y+s*l/2,w,.1,c)}}

const wall=[0xe8d3b0,0xd9a98c,0xf1ead9,0xb9cdd2,0xe3c06f,0xcfd6c4];let bt;
function building(x,y,w,d,h,tilt){bt=bt||wall.map(c=>canvasTex(64,64,g=>{g.fillStyle='#'+c.toString(16).padStart(6,'0');g.fillRect(0,0,64,64);g.fillStyle='#4d6472';g.fillRect(14,14,36,30);g.fillStyle='#fff8';g.fillRect(14,14,36,3);g.fillStyle='#0002';g.fillRect(8,46,48,5)},1,1));
 const t=bt[Math.floor(Math.random()*bt.length)].clone();t.repeat.set(Math.round(d/3.4),Math.round(h/3.2));t.needsUpdate=true;const b=new T.Mesh(new T.BoxGeometry(w,h,d),new T.MeshLambertMaterial({map:t}));b.position.set(x,h/2-.5,-y);b.rotation.x=-tilt;world.add(b);
 const s=box(.3,.9,d*.7,[0xc8323c,0x17479e,0x1f7a5c,0xd98a1c][Math.floor(Math.random()*4)],x-Math.sign(x)*(w/2+.1),3,-y);world.add(s)}
function trees(list,tilt){const n=list.length,tr=new T.InstancedMesh(new T.CylinderGeometry(.13,.2,2.6,6),cm(0x6b4a33),n),lf=new T.InstancedMesh(new T.IcosahedronGeometry(1.5,1),new T.MeshLambertMaterial({color:0x4f8a3c,flatShading:true}),n*2),o=new T.Object3D();
 list.forEach(([x,y],i)=>{const s=rnd(.85,1.2);o.scale.setScalar(s);o.rotation.set(-tilt,0,0);o.position.set(x,1.3*s,-y);o.updateMatrix();tr.setMatrixAt(i,o.matrix);for(const k of[0,1]){o.position.set(x+k*.6,(3.3+k*.9)*s,-y-k*.4);o.scale.setScalar(s*(k?.75:1));o.updateMatrix();lf.setMatrixAt(i*2+k,o.matrix)}});tr.frustumCulled=lf.frustumCulled=false;world.add(tr,lf)}
function scenery(x0,x1,y0,y1,tilt=0,skip=()=>false){const tl=[];for(let y=y0;y<y1;y+=19)for(const s of[-1,1]){const e=s<0?x0:x1;if(skip(y,s))continue;building(e+s*(8.5),y+rnd(-2,2),9,rnd(12,16),rnd(6,17),tilt);tl.push([e+s*2.6,y+9])}trees(tl,tilt)}
// Straight road with kerbs. x0 = left kerb, x1 = right kerb.
function road(x0=-3.5,x1=3.5,len=320,o={}){flat(-80,80,-80,len+160,-.03,'#b9ad87',.08);flat(x0,x1,-80,len+160,0,'#5d6066');
 for(const s of[-1,1]){const e=s<0?x0:x1;const w=flat(s<0?e-3:e,s<0?e:e+3,-80,len+160,.15,'#c4beb2');
  const n=Math.ceil((len+120)/2),k=new T.InstancedMesh(new T.BoxGeometry(.16,.17,2),new T.MeshLambertMaterial({color:0xffffff}),n),q=new T.Object3D(),c=new T.Color();for(let i=0;i<n;i++){q.position.set(e+s*.08,.08,-(-40+i*2));q.updateMatrix();k.setMatrixAt(i,q.matrix);k.setColorAt(i,c.set(i%2?0xf2f2ee:0x2a2b2e))}k.frustumCulled=false;world.add(k);
  addObs({kind:'kerb',x:e+s*1.5,y:len/2,w:3,l:len+240,h:0,side:s})}
 if(o.mid!==false)dashes(o.mid??0,-40,len+100);scenery(x0-3,x1+3,-30,len+90,o.tilt||0)}
function clearWorld(){world.traverse(m=>{if(m.isMesh){m.geometry.dispose();if(m.material.map?.isTexture){m.material.map.dispose();m.material.dispose()}}});scene.remove(world);world=new T.Group();scene.add(world);obs=[]}

// ---- things on the road (models face forward = -Z, centred)
function prism(pts,w,m,bev=.05){const s=new T.Shape();pts.forEach((p,i)=>i?s.lineTo(...p):s.moveTo(...p));s.closePath();const g=new T.ExtrudeGeometry(s,{depth:w-bev*2,bevelEnabled:bev>0,bevelSize:bev,bevelThickness:bev,bevelSegments:2});g.translate(0,0,-(w-bev*2)/2);g.rotateY(Math.PI/2);return new T.Mesh(g,typeof m==='object'?m:cm(m))}
let shTex;function shadow(w,l){shTex=shTex||canvasTex(64,64,g=>{const r=g.createRadialGradient(32,32,12,32,32,32);r.addColorStop(0,'rgba(0,0,0,.62)');r.addColorStop(1,'rgba(0,0,0,0)');g.fillStyle=r;g.fillRect(0,0,64,64)},1,1);const m=new T.Mesh(new T.PlaneGeometry(w*1.25,l*1.15),new T.MeshBasicMaterial({alphaMap:null,map:shTex.clone(),transparent:true,depthWrite:false}));m.material.map.needsUpdate=true;m.rotation.x=-Math.PI/2;m.position.y=.02;return m}
function wheels(g,xs,zs,r=.3,t=.19){for(const x of xs)for(const z of zs){const w=new T.Mesh(new T.CylinderGeometry(r,r,t,16),cm(0x17181b));w.rotation.z=Math.PI/2;w.position.set(x,r,z);const c=new T.Mesh(new T.CylinderGeometry(r*.58,r*.58,t+.02,12),cm(0xaeb4bb));c.rotation.z=Math.PI/2;c.position.copy(w.position);g.add(w,c)}}
function carModel(c=0xd9dde2,learner){const g=new T.Group(),L=1.925,W=1.7;
 g.add(prism([[-L+.08,.3],[-L+.05,.62],[-L+.12,.98],[.72,.95],[1.55,.86],[L-.07,.7],[L-.05,.3]],W,c));
 g.add(prism([[-L+.2,.95],[-L+.5,1.44],[.02,1.47],[.86,.95]],W-.22,0x26313a,.03));g.add(prism([[-L+.46,1.42],[-L+.55,1.49],[-.02,1.51],[.06,1.44]],W-.2,c,.03));
 for(const s of[-1,1]){g.add(box(.05,.5,.07,c,s*(W/2-.12),1.2,.62-.0));g.add(box(.26,.22,.05,0xd3172b,s*.68,.8,L-.03));g.add(box(.3,.14,.06,0xfdf6dc,s*.62,.68,-L+.04));g.add(box(.2,.13,.14,c,s*(W/2+.1),1.0,-.68));}
 g.add(box(W-.1,.17,.12,0x2b2d31,0,.42,L-.05),box(W-.1,.17,.12,0x2b2d31,0,.4,-L+.05),box(.5,.12,.03,0xffffff,0,.66,L+.0));
 if(learner){for(const z of[-L-.0,L+.02]){const p=new T.Mesh(new T.PlaneGeometry(.26,.26),new T.MeshBasicMaterial({map:canvasTex(64,64,k=>{k.fillStyle='#fff';k.fillRect(0,0,64,64);k.fillStyle='#d3172b';k.font='900 56px Arial';k.textAlign='center';k.fillText('L',32,53)},1,1),side:2}));p.position.set(-.45,.82,z+(z<0?-.03:.02));if(z<0)p.rotation.y=Math.PI;g.add(p)}}
 wheels(g,[-.73,.73],[-1.225,1.225]);g.add(shadow(W,3.85));g.userData={w:1.7,l:3.85};return g}
function autoModel(){const g=new T.Group();g.add(prism([[-1.25,.3],[-1.28,.95],[.6,.9],[1.2,.75],[1.25,.35]],1.25,0x2f8a4a));g.add(prism([[-1.25,1.55],[-1.2,1.75],[.7,1.72],[.95,1.5]],1.3,0xf2c21a));g.add(prism([[-1.27,.9],[-1.27,1.6],[-1.1,1.6],[-1.1,.9]],1.25,0xf2c21a,.02));g.add(box(.6,.3,.04,0x26313a,0,1.32,1.3));for(const s of[-1,1]){g.add(box(.05,.8,.05,0x222222,s*.58,1.2,-.75));g.add(box(.16,.14,.05,0xd3172b,s*.48,.72,1.29))}g.add(box(.4,.1,.03,0xf2c21a,0,.5,1.29),box(1.1,.7,.05,0x222831,0,1.2,-.2));wheels(g,[-.52,.52],[.85],.22,.12);wheels(g,[0],[-1],.22,.12);g.add(shadow(1.3,2.6));g.userData={w:1.3,l:2.6};return g}
function busModel(c=0xc8323c){const g=new T.Group();g.add(box(2.3,2.1,7.4,c,0,1.75,0),box(2.34,.7,6.6,0x2a3640,0,2.1,-.1),box(1.8,.9,.04,0x2a3640,0,2.1,3.71),box(2.32,.2,7.5,0x2b2d31,0,.65,0),box(.55,.14,.05,0xf2c21a,0,.95,3.73));for(const s of[-1,1])g.add(box(.18,.4,.05,0xffb000,s*1,1.2,3.72));wheels(g,[-1.0,1.0],[-2.4,2.3],.45,.25);g.add(shadow(2.3,7.4));g.userData={w:2.3,l:7.4};return g}
const skin=[0x8d5a3b,0xa9714b,0x6f4630],cloth=[0xd3172b,0xf0b400,0x7b3fa0,0x1f7a5c,0xe8701a,0x2866c4];
function person(k=1,c){const g=new T.Group(),q=new T.Group();c=c||cloth[Math.floor(Math.random()*6)];const bo=new T.Mesh(new T.CapsuleGeometry(.19,.42,4,10),cm(c));bo.position.y=1.12;const hd=new T.Mesh(new T.SphereGeometry(.125,12,10),cm(skin[Math.floor(Math.random()*3)]));hd.position.y=1.58;const hr=new T.Mesh(new T.SphereGeometry(.135,12,8,0,7,0,1.5),cm(0x1b1512));hr.position.y=1.6;q.add(bo,hd,hr);g.legs=[];for(const s of[-1,1]){const l=new T.Group();l.position.set(s*.09,.82,0);l.add(box(.13,.78,.15,0x2f3542,0,-.38,0),box(.13,.08,.26,0x17181b,0,-.78,-.05));q.add(l);g.legs.push(l);const a=box(.09,.55,.1,c,s*.25,1.13,0);q.add(a)}q.scale.setScalar(k);g.add(q,shadow(.6,.6));g.userData={w:.5,l:.5,walk(p){g.legs.forEach((l,i)=>l.rotation.x=Math.sin(p+i*Math.PI)*.55)}};return g}
function cyclist(motor){const g=new T.Group(),r=motor?.24:.33;wheels(g,[0],[-.55,.55],r,motor?.1:.05);if(motor)g.add(box(.36,.45,.7,0x2866c4,0,.62,.3),box(.34,.6,.1,0x2866c4,0,.65,-.42),box(.14,.1,.04,0xd3172b,0,.75,.67));else g.add(box(.05,.05,1,0x222222,0,.62,0),box(.05,.5,.05,0x222222,0,.75,.2));g.add(box(.55,.05,.05,0x222222,0,1.05,-.42));const p=person(1,motor?0xe8701a:0x1f7a5c);p.position.set(0,.18,.15);p.legs.forEach(l=>l.rotation.x=.7);p.children[1].visible=false;g.add(p);if(motor){const h=new T.Mesh(new T.SphereGeometry(.17,12,10),cm(0x17479e));h.position.set(0,1.79,.15);g.add(h)}g.add(shadow(.6,1.8));g.userData={w:.6,l:1.8};return g}
function cone(){const g=new T.Group(),c=new T.Mesh(new T.ConeGeometry(.17,.72,14),cm(0xe8501a));c.position.y=.38;const b=new T.Mesh(new T.CylinderGeometry(.075,.11,.16,14),cm(0xffffff));b.position.y=.42;g.add(c,b,box(.42,.05,.42,0x222222,0,.025,0));g.userData={w:.36,l:.36};return g}
function addObs(o){o.h=o.h||0;o.v=o.v||0;obs.push(o);if(o.mesh){o.w=o.w||o.mesh.userData.w;o.l=o.l||o.mesh.userData.l;world.add(o.mesh);syncObs(o)}return o}
function syncObs(o){if(o.mesh){o.mesh.position.set(o.x,o.mesh.position.y,-o.y);o.mesh.rotation.y=-o.h}}
const put=(kind,mesh,x,y,o={})=>addObs({kind,mesh,x,y,...o});
function signal(x,y){const g=new T.Group();g.add(box(.12,3.4,.12,0x3a3d42,0,1.7,0),box(.36,1,.25,0x17181b,0,3.3,0));g.l=[0xd3172b,0xf0b400,0x17a34a].map((c,i)=>{const m=new T.Mesh(new T.CircleGeometry(.12,16),new T.MeshBasicMaterial({color:c}));m.position.set(0,3.6-i*.3,.14);g.add(m);return m});g.set=n=>g.l.forEach((m,i)=>m.material.color.set(i===n?[0xff2b3f,0xffc21a,0x2be36b][i]:0x2b2d31));g.set(0);g.position.set(x,0,-y);world.add(g);return g}

// ---- the player's car: outside shell (layer 1), cabin seen by the driver (layer 2)
const player=new T.Group();scene.add(player);
const shell=carModel(0xe4e7e4,true);shell.position.z=-1.225;shell.traverse(o=>o.layers.set(1));player.add(shell);
const cabin=new T.Group();player.add(cabin);{
 const nx=16,ny=10,v=[],ix=[];for(let j=0;j<=ny;j++)for(let i=0;i<=nx;i++){const u=i/nx*2-1,t=j/ny,y=1.98+t*(CAR.edge.y-1.98);v.push(u*(.8-.06*t),.935-.085*t*t*1-(Math.abs(u)**4)*.07+(Math.abs(Math.abs(u)-.62)<.07?.008:0),-y)}
 for(let j=0;j<=0;j++)for(let i=0;i<=nx;i++){const u=i/nx*2-1;v.push(u*.74,.6,-CAR.front)}
 for(let j=0;j<=ny;j++)for(let i=0;i<nx;i++){const a=j*(nx+1)+i,b=a+nx+1;ix.push(a,a+1,b,b,a+1,b+1)}
 const g=new T.BufferGeometry();g.setAttribute('position',new T.Float32BufferAttribute(v,3));g.setIndex(ix);g.computeVertexNormals();cabin.add(new T.Mesh(g,new T.MeshLambertMaterial({color:0xd4d8d6,side:2})));
 const dk=0x202328;cabin.add(box(1.62,.3,.5,dk,0,.72,-1.76),box(1.6,.06,1.7,dk,0,1.5,-.5));
 for(const s of[-1,1]){cabin.add(box(.08,.95,2.5,dk,s*.82,.47,-.75));const p=box(.07,.85,.08,dk,s*.74,1.2,-1.62);p.rotation.x=.75;cabin.add(p);cabin.add(box(.07,.6,.14,dk,s*.8,1.2,-.35))}
 }cabin.traverse(o=>o.layers.set(2));
const dot=box(.05,.012,.16,new T.MeshBasicMaterial({color:0xd3172b}),0,.862,-CAR.edge.y+.09);dot.layers.set(2);player.add(dot);
// Ribbons on the road showing where the two sides of the car will go
const ribbons=[-1,1].map(s=>{const g=new T.BufferGeometry();g.setAttribute('position',new T.BufferAttribute(new Float32Array(26*6),3));const ix=[];for(let i=0;i<25;i++)ix.push(i*2,i*2+1,i*2+2,i*2+1,i*2+3,i*2+2);g.setIndex(ix);const m=new T.Mesh(g,new T.MeshBasicMaterial({color:0x2f7bff,transparent:true,opacity:.75,side:2,depthWrite:false}));m.frustumCulled=false;m.s=s;scene.add(m);return m});
function setRibbons(show,c,delta,rev){for(const r of ribbons){r.visible=show;if(!show)continue;const p=r.geometry.attributes.position;let x=c.x,y=c.y,h=c.h;const d=rev?-.3:.4;for(let i=0;i<26;i++){const ly=rev?CAR.rear:CAR.front;for(const k of[0,1]){const lx=r.s*(CAR.half+k*.07);p.setXYZ(i*2+k,x+lx*Math.cos(h)+ly*Math.sin(h),.03,-(y-lx*Math.sin(h)+ly*Math.cos(h)))}x+=d*Math.sin(h);y+=d*Math.cos(h);h+=d*Math.tan(delta)/CAR.base}p.needsUpdate=true}}
const tapeLine=new T.Mesh(new T.BoxGeometry(1,.04,.09),new T.MeshBasicMaterial({color:0xd3172b,depthTest:false}));tapeLine.renderOrder=9;tapeLine.visible=false;scene.add(tapeLine);

// ---- geometry: distance between convex shapes
const rect=(x,y,h,hw,r,f)=>[[-hw,r],[hw,r],[hw,f],[-hw,f]].map(([a,b])=>[x+a*Math.cos(h)+b*Math.sin(h),y-a*Math.sin(h)+b*Math.cos(h)]);
const obsPoly=o=>o.poly||rect(o.x,o.y,o.h,o.w/2,-o.l/2,o.l/2);
const carPoly=c=>rect(c.x,c.y,c.h,CAR.half,CAR.rear,CAR.front);
function overlap(A,B){for(const P of[A,B])for(let i=0;i<P.length;i++){const a=P[i],b=P[(i+1)%P.length],nx=b[1]-a[1],ny=a[0]-b[0];let a0=1/0,a1=-1/0,b0=1/0,b1=-1/0;for(const p of A){const d=p[0]*nx+p[1]*ny;a0=Math.min(a0,d);a1=Math.max(a1,d)}for(const p of B){const d=p[0]*nx+p[1]*ny;b0=Math.min(b0,d);b1=Math.max(b1,d)}if(a1<=b0||b1<=a0)return false}return true}
function near(A,B){if(overlap(A,B))return{d:0,p:A[0],q:A[0]};let r={d:1/0};const go=(P,Q,sw)=>{for(const p of P)for(let i=0;i<Q.length;i++){const a=Q[i],b=Q[(i+1)%Q.length],dx=b[0]-a[0],dy=b[1]-a[1],t=clamp(((p[0]-a[0])*dx+(p[1]-a[1])*dy)/(dx*dx+dy*dy||1),0,1),q=[a[0]+t*dx,a[1]+t*dy],d=Math.hypot(p[0]-q[0],p[1]-q[1]);if(d<r.d-1e-6)r=sw?{d,p:q,q:p}:{d,p,q}}};go(A,B);go(B,A,1);return r}
const toLocal=(c,x,y)=>{const dx=x-c.x,dy=y-c.y;return[dx*Math.cos(c.h)-dy*Math.sin(c.h),dx*Math.sin(c.h)+dy*Math.cos(c.h)]};
