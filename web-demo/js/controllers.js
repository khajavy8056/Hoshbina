// کنترلرهای جانبی (Pure-Pursuit + Stanley) و طولی (PID) — ترجمه از Python
class PurePursuit {
  constructor(opts={}) {
    this.Lmin = opts.lookahead_min ?? 1.5;
    this.Lmax = opts.lookahead_max ?? 3.0;
    this.k = opts.lookahead_speed_k ?? 0.5;
    this.maxSteer = opts.max_steer_deg ?? 35.0;
  }
  lookahead(speed) {
    const L = this.Lmin + this.k*Math.abs(speed);
    return Math.max(this.Lmin, Math.min(this.Lmax, L));
  }
  compute(lx, ly, speed) {
    // lx: جلو (متر)، ly: چپ (متر) — در frame بدن
    const L = this.lookahead(speed);
    if (lx <= 0) return Math.sign(ly||1)*this.maxSteer;
    const alpha = Math.atan2(ly, lx);
    const curv = 2*Math.sin(alpha)/L;
    // تقریب زاویه فرمان (عابر)
    let steerDeg = curv * 60; // ضریب بهره برای عابر
    return clamp(steerDeg, -this.maxSteer, this.maxSteer);
  }
}

class Stanley {
  constructor(opts={}) {
    this.k = opts.k_e ?? 2.0;
    this.ksoft = opts.k_soft ?? 0.5;
    this.kyaw = opts.k_yaw ?? 1.0;
    this.maxSteer = opts.max_steer_deg ?? 35.0;
  }
  compute(lateralError, headingError, speed) {
    const v = Math.max(speed, 0.3);
    const headTerm = this.kyaw * headingError;
    const latTerm = Math.atan2(this.k*lateralError, v + this.ksoft);
    let deg = (headTerm + latTerm)*180/Math.PI;
    return clamp(deg, -this.maxSteer, this.maxSteer);
  }
}

class FusedLateral {
  constructor() {
    this.pp = new PurePursuit();
    this.st = new Stanley();
    this.lastSteer = 0;
  }
  compute(lx, ly, lateralErr, headingErr, curvature, speed) {
    const sPP = this.pp.compute(lx, ly, speed);
    const sST = this.st.compute(lateralErr, headingErr, speed);
    const cw = Math.min(1, Math.abs(curvature));
    const wST = 0.3 + 0.6*cw;
    const wPP = 1 - wST;
    let fused = wPP*sPP + wST*sST;
    const a=0.4;
    const smoothed = a*fused + (1-a)*this.lastSteer;
    this.lastSteer = smoothed;
    return smoothed;
  }
  steerToSentence(deg) {
    const a=Math.abs(deg);
    const side = deg>0 ? "راست" : "چپ";
    if (a<3) return {text:"مستقیم ادامه بده", pat:"NONE"};
    if (a<10) return {text:"کمی به "+side, pat:"SHORT_"+side};
    if (a<22) return {text:"به "+side+" متمایل شو", pat:side};
    return {text:"به "+side+" بچرخ", pat:"STRONG_"+side};
  }
}

class SpeedController {
  constructor() {
    this.kp=0.4; this.ki=0.05; this.kd=0.1;
    this.maxSpeed=1.1; this.minSpeed=0.5;
    this.v=0; this.iErr=0; this.prevErr=0;
  }
  reset(){ this.v=0; this.iErr=0; this.prevErr=0; }
  targetSpeed(curvature, nearestDist, obsSpeed, caution){
    let t = this.maxSpeed;
    const cf = Math.max(0.4, 1 - 2*Math.abs(curvature));
    t *= cf;
    if (nearestDist!=null){
      if (nearestDist<2.5) t*=0.3;
      else if (nearestDist<5) t*=0.6;
      if (obsSpeed!=null && obsSpeed<-0.3) t*=0.5;
    }
    if (caution>=2) t=0;
    else if (caution===1) t=Math.min(t, this.minSpeed);
    return Math.max(0,t);
  }
  update(speed, target, dt=0.1, stop=false){
    if (stop){ this.v = Math.max(0, this.v - 3*dt); return {accel:-3, target:0, v:this.v, shouldStop:this.v<0.05};}
    const e = target - speed;
    this.iErr = clamp(this.iErr + e*dt, -1, 1);
    const d = (e-this.prevErr)/Math.max(dt,1e-3);
    const u = this.kp*e + this.ki*this.iErr + this.kd*d;
    this.prevErr = e;
    this.v = Math.max(0, this.v + u*dt);
    return {accel:u, target, v:this.v, shouldStop:this.v<0.05 && target<0.05};
  }
}

// پیش‌بینی حرکت موانع (فیلتر آلفا-بتای ساده)
class ObstaclePredictor {
  constructor(horizon=2.0){
    this.horizon=horizon;
    this.tracks = {}; this.nextId=1;
  }
  update(dets, now){
    // dets: [{x,y,vx,vy}]
    const used = new Set();
    for (const d of dets){
      let best=null, bestD=0.8;
      for (const [id,t] of Object.entries(this.tracks)){
        if (used.has(id)) continue;
        const dd=Math.hypot(t.x-d.x, t.y-d.y);
        if (dd<bestD){bestD=dd; best=id;}
      }
      if (best){
        used.add(best);
        const t=this.tracks[best];
        const a=0.6, b=0.3;
        t.vx = b*d.vx + (1-b)*t.vx;
        t.vy = b*d.vy + (1-b)*t.vy;
        t.x = a*d.x + (1-a)*t.x;
        t.y = a*d.y + (1-a)*t.y;
        t.lastSeen = now; t.age++;
      } else {
        const id=this.nextId++;
        this.tracks[id] = {id, x:d.x, y:d.y, vx:d.vx||0, vy:d.vy||0, age:1, lastSeen:now};
        used.add(id);
      }
    }
    // حذف tracks قدیمی
    for (const [id,t] of Object.entries(this.tracks)){
      if (now - t.lastSeen > 1.0) delete this.tracks[id];
    }
    return Object.values(this.tracks);
  }
  futurePositions(t){
    return Object.values(this.tracks)
      .filter(tr=>tr.age>2)
      .map(tr=>({id:tr.id, x:tr.x+tr.vx*t, y:tr.y+tr.vy*t}));
  }
}

// TTC (time-to-collision)
function minTTC(egoPath, obsFutures, dt=0.2, safeR=0.7){
  let minT=null;
  for (let i=0;i<egoPath.length;i++){
    const [ex,ey]=egoPath[i]; const t=i*dt;
    for (const o of obsFutures){
      const d=Math.hypot(ex-o.x, ey-o.y);
      if (d<safeR){ if (minT==null||t<minT) minT=t; }
    }
  }
  return minT;
}

function predictEgoPath(speed, steerDeg, horizon=2.0, dt=0.2){
  // مدل دوچرخ ساده در frame بدن
  const path=[[0,0]];
  let x=0,y=0,h=0;
  const w = steerDeg*Math.PI/180 * 0.3; // نرخ چرخش تقریبی
  const v = Math.max(speed, 0.3);
  for (let t=0;t<horizon;t+=dt){
    x += v*Math.cos(h)*dt;
    y += v*Math.sin(h)*dt;
    h += w*dt;
    path.push([x,y]);
  }
  return path;
}

function steeringToHaptic(deg, danger){
  const s = clamp(deg/25, -1, 1);
  let left=0, right=0;
  let pat="NONE";
  const base = 0.2 + 0.6*Math.abs(s);
  if (danger>=2) { left=1; right=1; pat="CONTINUOUS"; }
  else if (danger===1) { pat="CADENCE"; if (s>0.15) right=base; else if (s<-0.15) left=base; else {left=0.3;right=0.3;}}
  else {
    if (s>0.15) right=base;
    else if (s<-0.15) left=base;
    else { left=0.1; right=0.1; pat="SHORT"; }
  }
  return {left,right,pattern:pat};
}
