// ادراک (Perception) — در نسخه دمو از سه روش تشخیص ساده/مدل استفاده می‌کنیم
// خروجی همه روش‌ها: موانع به صورت {x,y,dist,cls} در frame بدن دوربین
// (x=جلو متر، y=چپ متر).

// === FOV فرضی دوربین: افقی ۷۰ درجه ===
const CAM_FOV_DEG = 70;
const CAM_FOV_RAD = CAM_FOV_DEG*Math.PI/180;
const FRAME_WIDTH_METERS_AT = (dist) => 2*Math.tan(CAM_FOV_RAD/2)*dist;

function bboxToLocal(bbox, W, H, className, conf) {
  // bbox: {x,y,w,h} در پیکسل (نرمال 0..1 در صورت مدل coco-ssd)
  // باز می‌گرداند: مانع در frame دوربین (x=جلو، y=چپ)
  const cx = bbox.x + bbox.w/2;  // 0..1
  const bh = bbox.h;              // 0..1
  // ارتفاع واقعی تقریبی (متر)
  const realH = ESTIMATED_REAL_HEIGHT[className] || 1.5;
  // pixel height normalized: bh / 1 → ارتفاع زاویه‌ای = bh * FOV_vert
  const FOV_VERT_RAD = 55*Math.PI/180;
  const ang = bh * FOV_VERT_RAD;
  let dist = 30;
  if (ang>0.01) dist = realH / (2*Math.tan(ang/2));
  dist = Math.max(0.5, Math.min(15, dist));
  // انحراف افقی: cx-0.5  در  [-0.5, 0.5]
  const dxn = (cx - 0.5);  // -0.5..0.5, مثبت سمت راست
  // در دوربین (ما y چپ را مثبت می‌گیریم) → lateral = -dxn*width_at_dist
  const y = -dxn * FRAME_WIDTH_METERS_AT(dist);
  return {x:dist, y, dist, cls:className, conf, vx:0, vy:0};
}

const ESTIMATED_REAL_HEIGHT = {
  "person":1.7, "car":1.5, "truck":2.5, "bus":3.0, "motorcycle":1.1,
  "bicycle":1.1, "traffic light":0.5, "stop sign":0.6, "chair":0.9,
  "bench":0.9, "fire hydrant":0.8, "dog":0.6, "obstacle":1.5,
  "motion":1.5, "red":1.0
};

class MotionDetector {
  constructor(){ this.bg = null; }
  reset(){ this.bg=null; }
  detect(imgData, W, H){
    // میانگین‌گیری ساده پس‌زمینه + آستانه
    const obs=[];
    if (!this.bg){ this.bg = new Float32Array(W*H); for(let i=0;i<W*H;i++) this.bg[i]=imgData[i*4]; return obs;}
    const mask = new Uint8Array(W*H);
    let sumDiff=0;
    for(let i=0;i<W*H;i++){
      const g=imgData[i*4];
      const diff=Math.abs(g-this.bg[i]);
      this.bg[i] = 0.9*this.bg[i] + 0.1*g;
      if (diff>25){ mask[i]=1; sumDiff++; }
    }
    if (sumDiff < 500) return obs;
    // یافتن باندینگ‌باکس نقاط متحرک
    let minX=W,minY=H,maxX=0,maxY=0,count=0;
    // Sample در مرکز H به پایین (نیمه پایینی)
    for(let y=H*0.4;y<H;y+=4){
      for(let x=0;x<W;x+=4){
        if (mask[y*W+x]){
          if (x<minX) minX=x; if (x>maxX) maxX=x;
          if (y<minY) minY=y; if (y>maxY) maxY=y;
          count++;
        }
      }
    }
    if (count<40) return obs;
    const bbox = {
      x: minX/W, y: minY/H,
      w: (maxX-minX)/W, h: (maxY-minY)/H
    };
    obs.push(bboxToLocal(bbox,W,H,"motion",0.6));
    return obs;
  }
}

class ColorDetector {
  constructor(){}
  reset(){}
  detect(imgData, W, H){
    // اجسام قرمز در نیمه پایینی تصویر
    const obs=[];
    let sumR=0,sumR_c=0,minR_x=W,maxR_x=0,minR_y=H,maxR_y=0;
    for (let y=Math.floor(H*0.4); y<H; y+=5){
      for (let x=0;x<W;x+=5){
        const i=(y*W+x)*4;
        const r=imgData[i], g=imgData[i+1], b=imgData[i+2];
        if (r>100 && r>g*1.6 && r>b*1.4){
          sumR++;
          if(x<minR_x)minR_x=x; if(x>maxR_x)maxR_x=x;
          if(y<minR_y)minR_y=y; if(y>maxR_y)maxR_y=y;
        }
      }
    }
    if (sumR<80) return obs;
    const bbox={x:minR_x/W,y:minR_y/H,w:(maxR_x-minR_x)/W,h:(maxR_y-minR_y)/H};
    obs.push(bboxToLocal(bbox,W,H,"car",0.7));
    return obs;
  }
}

let cocoModel=null;
async function initCoco(){
  if (!cocoModel){
    cocoModel = await cocoSsd.load({base:"lite_mobilenet_v2"});
  }
  return cocoModel;
}

async function detectCoco(canvas, ctx){
  if (!cocoModel) return [];
  const predictions = await cocoModel.detect(canvas, 8, 0.45);
  const W=canvas.width, H=canvas.height;
  const obs=[];
  for (const p of predictions){
    const [x,y,w,h] = p.bbox;
    obs.push(bboxToLocal({x:x/W,y:y/H,w:w/W,h:h/H}, W, H, p.class, p.score));
  }
  return obs;
}
