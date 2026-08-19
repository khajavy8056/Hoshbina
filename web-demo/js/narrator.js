// راوی صوتی فارسی + لرزش ویبره (روی موبایل)
class PersianNarrator {
  constructor(){
    this.voice = null;
    this.queue=[];
    this.speaking=false;
    this.lastTime=0;
    this.cooldown=1400;
    if ('speechSynthesis' in window){
      const pickVoice = () => {
        const vs = speechSynthesis.getVoices();
        this.voice = vs.find(v=>/fa|persian/i.test(v.lang) || /فارسی|persian/i.test(v.name))
                  || vs.find(v=>v.default) || null;
      };
      pickVoice();
      speechSynthesis.onvoiceschanged = pickVoice;
    }
  }
  say(text, priority="info"){
    if (!text) return;
    const now=performance.now();
    if (priority!=="danger" && now-this.lastTime<this.cooldown) return;
    this.lastTime = now;
    if (!('speechSynthesis' in window)) { console.log("🔊",text); return; }
    if (priority==="danger") speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(text);
    u.lang = "fa-IR";
    u.rate = 1.0;
    if (this.voice) u.voice = this.voice;
    speechSynthesis.speak(u);
    if (navigator.vibrate){
      if (priority==="danger") navigator.vibrate([200,100,200,100,400]);
      else if (priority==="warn") navigator.vibrate(120);
      else navigator.vibrate(30);
    }
  }
  stop(){ if ('speechSynthesis' in window) speechSynthesis.cancel(); }
}

// ترجمه جهت‌ها به عبارات غنی‌تر برای ایمنی
function dangerVoice(track, distance){
  if (distance < 2.0) return "ایست! فوراً توقف کن.";
  if (track.cls==="car" || track.cls==="truck" || track.cls==="bus") {
    const side = track.y>0.3 ? "چپ" : (track.y<-0.3 ? "راست" : "جلو");
    return `خودرو ${side}، ${Math.round(distance)} متر، آهسته کن.`;
  }
  const side = track.y>0.3 ? "چپ" : (track.y<-0.3 ? "راست" : "جلو");
  return `مانع ${side}، ${Math.round(distance)} متر.`;
}
