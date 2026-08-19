// مسیر مرجع (Trajectory) — ترجمه از control/trajectory.py به JS
class Waypoint {
  constructor(x, y, heading, speed=1.0) {
    this.x=x; this.y=y; this.heading=heading; this.speed=speed;
  }
}

class Trajectory {
  constructor(points) {
    // points: [{x,y,heading,speed}]
    this.points = points;
    this._pos = points.map(p => [p.x, p.y]);
  }

  static fromCoords(coords, desiredSpeed=1.0) {
    const wps = [];
    for (let i=0;i<coords.length;i++){
      const [x,y] = coords[i];
      let dx, dy;
      if (i===0) { dx=coords[1][0]-x; dy=coords[1][1]-y; }
      else if (i===coords.length-1) { dx=x-coords[i-1][0]; dy=y-coords[i-1][1]; }
      else { dx=coords[i+1][0]-coords[i-1][0]; dy=coords[i+1][1]-coords[i-1][1]; }
      const h = Math.atan2(dy, dx);
      wps.push(new Waypoint(x,y,h,desiredSpeed));
    }
    return new Trajectory(wps);
  }

  closestPoint(x, y) {
    let bestIdx=0, bestLat=Infinity, bestS=0;
    let bestSignedLat = 0;
    for (let i=0;i<this._pos.length-1;i++){
      const ax=this._pos[i][0], ay=this._pos[i][1];
      const bx=this._pos[i+1][0], by=this._pos[i+1][1];
      const abx=bx-ax, aby=by-ay;
      const ab2=abx*abx+aby*aby;
      if (ab2<1e-9) continue;
      let t=((x-ax)*abx + (y-ay)*aby)/ab2;
      t=Math.max(0,Math.min(1,t));
      const px=ax+t*abx, py=ay+t*aby;
      const dx=x-px, dy=y-py;
      const dist=Math.hypot(dx,dy);
      if (dist < Math.abs(bestLat)) {
        bestLat=dist;
        bestIdx=i;
        bestS=t;
        // signed lateral error: cross product ab × ap
        const cross = abx*(y-ay) - aby*(x-ax);
        bestSignedLat = Math.sign(cross)*dist;
      }
    }
    return {
      idx: bestIdx,
      lateralError: bestSignedLat,
      s: bestS,
      pathHeading: this.points[bestIdx].heading,
    };
  }

  lookaheadPoint(x, y, lookahead) {
    const cp = this.closestPoint(x,y);
    let acc=0;
    let cx,cy;
    const start = this._pos[cp.idx];
    const nextp = this._pos[cp.idx+1];
    if (!nextp) return {gx:start[0], gy:start[1], idx:cp.idx};
    // interpolate from cp
    const ax = start[0]*(1-cp.s) + nextp[0]*cp.s;
    const ay = start[1]*(1-cp.s) + nextp[1]*cp.s;
    cx=ax; cy=ay;
    let gi=cp.idx;
    for (let i=cp.idx;i<this._pos.length-1;i++){
      const a = (i===cp.idx) ? [ax,ay] : this._pos[i];
      const b = this._pos[i+1];
      const seg=Math.hypot(b[0]-a[0], b[1]-a[1]);
      if (acc+seg >= lookahead) {
        const t=(lookahead-acc)/Math.max(seg,1e-6);
        cx=a[0]+t*(b[0]-a[0]); cy=a[1]+t*(b[1]-a[1]);
        gi=i; break;
      }
      acc+=seg;
      cx=b[0]; cy=b[1]; gi=i+1;
    }
    return {gx:cx, gy:cy, idx:gi};
  }

  curvatureAt(i) {
    if (i<1 || i>=this._pos.length-1) return 0;
    const a=this._pos[i-1], b=this._pos[i], c=this._pos[i+1];
    const abx=b[0]-a[0], aby=b[1]-a[1];
    const bcx=c[0]-b[0], bcy=c[1]-b[1];
    const acx=c[0]-a[0], acy=c[1]-a[1];
    const cross = abx*bcy - aby*bcx;
    const denom = Math.hypot(abx,aby)*Math.hypot(bcx,bcy)*Math.hypot(acx,acy);
    if (denom<1e-6) return 0;
    return 2*cross/denom;
  }
}

function headingDiff(a, b) {
  let d=a-b;
  while (d>Math.PI) d-=2*Math.PI;
  while (d<-Math.PI) d+=2*Math.PI;
  return d;
}

// Easing
function clamp(v, lo, hi) { return Math.max(lo,Math.min(hi,v)); }
