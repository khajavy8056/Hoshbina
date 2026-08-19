// ==========================================================
// هوش‌بینا — اپلیکیشن اصلی دمو وب
// ==========================================================
const video = document.getElementById('video');
const overlay = document.getElementById('overlay');
const octx = overlay.getContext('2d');
const bevCanvas = document.getElementById('bev');
const bctx = bevCanvas.getContext('2d');
const cmdBox = document.getElementById('cmdBox');
const cmdText = document.getElementById('cmdText');
const cmdSub = document.getElementById('cmdSub');
const hmL = document.getElementById('hmL'), hmC=document.getElementById('hmC'), hmR=document.getElementById('hmR');
const btnStart=document.getElementById('btnStart'), btnStop=document.getElementById('btnStop');
const detMode = document.getElementById('detMode');
const routeText = document.getElementById('routeText');
const log = document.getElementById('log');

const stSteer=document.getElementById('stSteer'), stSpeed=document.getElementById('stSpeed');
const stLat=document.getElementById('stLat'), stObs=document.getElementById('stObs'), stTTC=document.getElementById('stTTC'), stFps=document.getElementById('stFps');
const liveDot = document.getElementById('liveDot');

const narrator = new PersianNarrator();
const lat = new FusedLateral();
const lon = new SpeedController();
const pred = new ObstaclePredictor();

let stream=null, model=null, rafId=null;
let running=false;
let trajectory=null;
let lastProcess = 0;
let egoState = {x:0, y:0, heading:0, speed:1.0}; // در web-demo، کاربر در (0,0) ثابت فرض
let fpsLast = performance.now(), fpsFrames=0, fps=0;
let lastLog="";

const motionDet = new MotionDetector();
const colorDet = new ColorDetector();

function logLine(s){
  if (s===lastLog) return;
  lastLog=s;
  const t=new Date().toLocaleTimeString();
  log.textContent = `[${t}] ${s}\n` + log.textContent;
  if (log.textContent.length>5000) log.textContent = log.textContent.slice(0,5000);
}

// خواندن مسیر از textarea
function parseRoute() {
  const lines = routeText.value.trim().split('\n').map(l=>l.trim()).filter(Boolean);
  const pts = lines.map(l => {
    const [x,y] = l.split(',').map(Number);
    return [x||0, y||0];
  });
  if (pts.length<2) return null;
  return Trajectory.fromCoords(pts);
}

// شروع وب‌کم
async function startCamera(){
  try {
    stream = await navigator.mediaDevices.getUserMedia({video:{facingMode:"environment", width:{ideal:640}, height:{ideal:480}}, audio:false});
    video.srcObject = stream;
    await new Promise(r=>video.onloadedmetadata=r);
    video.play();
    overlay.width = video.videoWidth;
    overlay.height = video.videoHeight;
    return true;
  } catch(e){
    alert("دوربین در دسترس نیست: "+e.message);
    return false;
  }
}

function stopCamera(){
  if (stream) stream.getTracks().forEach(t=>t.stop());
  stream=null;
  if (rafId) cancelAnimationFrame(rafId);
}

// پردازش هر فریم
async function processFrame(now){
  if (!running) return;
  rafId = requestAnimationFrame(processFrame);
  if (!video.videoWidth) return;

  // رسم تصویر و گرفتن پیکسل برای آنالیز
  octx.clearRect(0,0,overlay.width,overlay.height);
  // نمایش ویدیو به طور مستقیم توسط <video> در CSS
  // پردازش با canvas off-screen
  const off = document.createElement('canvas');
  off.width=160; off.height=120; // کوچک برای سرعت
  const c = off.getContext('2d');
  c.drawImage(video, 0,0,off.width,off.height);
  const imgData = c.getImageData(0,0,off.width,off.height);
  const W=off.width, H=off.height;

  // انتخاب روش تشخیص
  let obstacles=[];
  const mode = detMode.value;
  if (mode==="motion") obstacles = motionDet.detect(imgData.data, W, H);
  else if (mode==="color") obstacles = colorDet.detect(imgData.data, W, H);
  else if (mode==="cocossd"){
    try {
      const dets = await detectCoco(off, c);
      obstacles = dets;
    } catch(e){ console.warn("coco",e); }
  }

  // اگر مسیر تنظیم نشده، از خط وسط به‌عنوان مسیر پیش‌فرض استفاده کن
  if (!trajectory) trajectory = parseRoute() || buildDefaultRoute();
  // نقطه lookahead روی مسیر
  const lp = trajectory.lookaheadPoint(0,0, lat.pp.lookahead(1.0));
  // به frame بدن (چون کاربر همیشه مرکز و روبه‌جلوست، هدف را تبدیل به دستگاه بدن):
  const cp = trajectory.closestPoint(0,0);
  const lx = lp.gx;  // x global = جلو
  const ly = lp.gy;  // y global = چپ

  // کنترل جانبی
  const steer = lat.compute(lx, ly, cp.lateralError, -cp.pathHeading /* headingErr */,
                             trajectory.curvatureAt(lp.idx), 1.0);

  // TTC & caution
  const tracks = pred.update(obstacles.map(o=>({x:o.x,y:o.y,vx:o.vx||0,vy:o.vy||0})), now/1000);
  const future = pred.futurePositions(1.0);
  const egoPath = predictEgoPath(1.0, steer);
  const ttc = minTTC(egoPath, future);
  const nearest = obstacles.reduce((m,o)=> m===null || o.dist<m.dist ? o : m, null);
  let caution=0, stop=false;
  if (ttc!==null && ttc<1.0) { caution=2; stop=true; }
  else if (ttc!==null && ttc<2.0) { caution=1; }
  else if (nearest && nearest.dist<1.5) { caution=2; stop=true; }
  else if (nearest && nearest.dist<3) { caution=1; }

  // سرعت هدف
  const nearSpd = nearest ? nearest.vx : null;
  const tgt = lon.targetSpeed(trajectory.curvatureAt(lp.idx), nearest?.dist, nearSpd, caution);
  const lonOut = lon.update(1.0, tgt, 0.1, stop);

  // جمله هدایت
  let sent = lat.steerToSentence(steer);
  let voiceMsg = sent.text;
  let prio = "info";
  if (caution>=2) { voiceMsg = dangerVoice(nearest, nearest?.dist||2); prio="danger"; }
  else if (caution===1) { voiceMsg = "احتیاط، "+sent.text; prio="warn"; }

  // نمایش
  cmdBox.className = "cmd-box " + (prio==="danger"?"cmd-danger":prio==="warn"?"cmd-warn":"cmd-ok");
  cmdText.textContent = voiceMsg;
  cmdSub.textContent = `فرمان ${steer.toFixed(1)}° | سرعت هدف ${tgt.toFixed(1)} m/s` + (stop?"  [توقف]":"");
  // هاپتیک
  const h = steeringToHaptic(steer, caution);
  hmL.classList.toggle('on', h.left>0.3);
  hmR.classList.toggle('on', h.right>0.3);
  hmC.classList.toggle('on', caution>=2);

  // آمار
  stSteer.textContent = `${steer>0?"+":""}${steer.toFixed(1)}°`;
  stSpeed.textContent = `${tgt.toFixed(1)} m/s`;
  stLat.textContent = `${cp.lateralError.toFixed(2)} m`;
  stObs.textContent = nearest?`${nearest.dist.toFixed(1)} m`:"—";
  stTTC.textContent = ttc!==null?`${ttc.toFixed(1)}s`:"—";
  fpsFrames++;
  if (now-fpsLast>1000){
    fps=fpsFrames; fpsFrames=0; fpsLast=now;
    stFps.textContent=fps+" fps";
  }

  // TTS (فقط در صورت تغییر پیام)
  if (voiceMsg){ narrator.say(voiceMsg, prio); logLine(voiceMsg); }

  // رسم باندینگ‌باکس‌ها روی overlay
  drawDetections(obstacles, off.width, off.height);
  // رسم BEV
  drawBEV(trajectory, egoPath, tracks, lp, steer);
}

function buildDefaultRoute(){
  // یک مسیر مستقیم ساده ۵۰ متر
  const pts=[];
  for (let i=0;i<50;i++) pts.push([i*0.5,0]);
  return Trajectory.fromCoords(pts);
}

// رسم باندینگ‌باکس‌ها
function drawDetections(obs, w, h){
  // چون off-canvas کوچک است، باید به اندازه overlay اسکیل کنیم
  const sx = overlay.width/w, sy=overlay.height/h;
  octx.lineWidth = 3;
  octx.font = "16px sans-serif";
  for (const o of obs){
    // bbox از bboxToLocal? فعلاً نداریم؛ فقط به صورت کادر کلی قرمز در بخش حرکت
    // در حالت motion و color ما bbox ندادیم — صرفاً جهت نمایش یک کادر قرمز در وسط می‌کشیم.
    octx.strokeStyle = o.cls==="car" || caution>=2 ? "#ff4444" : "#ffaa00";
    const distFrac = Math.max(0.3, 1 - o.dist/10);
    const cx = overlay.width/2 + (-o.y*50); // تخمین
    const bw = 80*distFrac, bh=100*distFrac;
    octx.strokeRect(cx-bw/2, overlay.height-bh-40, bw, bh);
    octx.fillStyle="#ff4444";
    octx.fillText(`${o.cls} ${o.dist.toFixed(1)}m`, cx-bw/2, overlay.height-bh-45);
  }
}

// رسم نمای پرنده
function drawBEV(traj, egoPath, tracks, lp, steer){
  const W=bevCanvas.width, H=bevCanvas.height;
  bctx.fillStyle="#0d1117"; bctx.fillRect(0,0,W,H);
  // محورها: کاربر در (W/2, H-20)؛ بالا=جلو، راست=راست
  const ppm = 18; // pixels per meter
  const ox=W/2, oy=H-20;
  function toPx(x,y){ return [ox + y*ppm, oy - x*ppm]; } // x جلو، y چپ (ما y چپ مثبت)
  // grid
  bctx.strokeStyle="#222"; bctx.lineWidth=1;
  for (let m=2;m<14;m+=2){
    const [,y1]=toPx(m, -6); const [,y2]=toPx(m, 6);
    bctx.beginPath(); bctx.moveTo(5,y1); bctx.lineTo(W-5,y1); bctx.stroke();
  }
  // مسیر مرجع
  bctx.strokeStyle="#2ea043"; bctx.lineWidth=4; bctx.beginPath();
  let first=true;
  for (const p of traj._pos){
    // نقاط traj global هستند - در local (0,0) شروع می‌شوند
    const [px,py]=toPx(p[0], p[1]);
    if (first){bctx.moveTo(px,py); first=false;} else bctx.lineTo(px,py);
  }
  bctx.stroke();
  // مسیر پیش‌بینی ego
  bctx.strokeStyle="#58a6ff"; bctx.lineWidth=2; bctx.setLineDash([4,4]);
  bctx.beginPath(); first=true;
  for (const [x,y] of egoPath){
    const [px,py]=toPx(x,y);
    if (first){bctx.moveTo(px,py);first=false;} else bctx.lineTo(px,py);
  }
  bctx.stroke(); bctx.setLineDash([]);
  // موانع
  for (const t of tracks){
    const [px,py]=toPx(t.x,t.y);
    bctx.fillStyle = (caution>=2 && t.dist<2.5)?"#f85149":"#d29922";
    bctx.beginPath(); bctx.arc(px,py, 6,0,Math.PI*2); bctx.fill();
  }
  // کاربر
  bctx.fillStyle="#fff";
  bctx.beginPath(); bctx.arc(ox, oy, 6,0,Math.PI*2); bctx.fill();
  // جهت
  const headingRad = steer*Math.PI/180*0.3;
  bctx.strokeStyle="#fff"; bctx.lineWidth=3;
  bctx.beginPath(); bctx.moveTo(ox,oy);
  bctx.lineTo(ox+Math.sin(headingRad)*30, oy-Math.cos(headingRad)*30);
  bctx.stroke();
  // lookahead
  const [gx,gy]=toPx(lp.gx,lp.gy);
  bctx.fillStyle="#3fb950"; bctx.beginPath(); bctx.arc(gx,gy,5,0,Math.PI*2);bctx.fill();
  // labels
  bctx.fillStyle="#8b949e"; bctx.font="11px sans-serif";
  bctx.fillText("جلو ↑", 5, 14);
  bctx.fillText("چپ", 5, H-5);
  bctx.fillText("راست", W-40, H-5);
}

// ===== رویدادها =====
btnStart.addEventListener('click', async ()=>{
  btnStart.disabled=true;
  if (mode.value==="cocossd"){
    cmdText.textContent="در حال بارگذاری مدل COCO-SSD...";
    await initCoco().catch(e=>alert("خطا در بارگذاری مدل: "+e.message));
  }
  const ok = await startCamera();
  if (!ok){ btnStart.disabled=false; return; }
  narrator.say("هوش‌بینا فعال شد.", "info");
  running=true;
  btnStop.disabled=false;
  liveDot.style.visibility="visible";
  lastProcess=performance.now();
  trajectory = parseRoute();
  rafId = requestAnimationFrame(processFrame);
});

btnStop.addEventListener('click', ()=>{
  running=false;
  stopCamera();
  narrator.stop();
  btnStart.disabled=false; btnStop.disabled=true;
  cmdText.textContent="متوقف شد"; cmdSub.textContent="";
  liveDot.style.visibility="hidden";
  hmL.classList.remove('on'); hmR.classList.remove('on'); hmC.classList.remove('on');
  logLine("توقف شد.");
});

// به‌روزرسانی مسیر از textarea
routeText.addEventListener('input', ()=>{
  trajectory = parseRoute() || buildDefaultRoute();
});

window.addEventListener('load', ()=>{
  trajectory = parseRoute() || buildDefaultRoute();
  drawBEV(trajectory, [[0,0]], [], {gx:5,gy:0}, 0);
});
