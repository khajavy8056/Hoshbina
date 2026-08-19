# هوش‌بینا (Hoshbina) 👁
### سیستم هوشمند راهنمای نابینایان با دوربین موبایل، هوش مصنوعی و هدایت صوتی فارسی

---

## 🎯 ایده کلی

اپلیکیشنی اندرویدی که مثل یک «سگ راهنمای دیجیتال» کار می‌کند، ولی برای مسیرهای روزمره:

1. **فردی بینا (والد، معلم، همراه)** یک بار **با دوربین خودِ اپ** مسیر را اسکن می‌کند.
   سیستم خودکار یک نقشه سه‌بعدی معنایی از مسیر می‌سازد: کجا جدول است، کجا جوب،
   کجا تیر چراغ‌برق، کجا پله، کجا خط عابر، کجا معمولاً خودرو پارک می‌شود.
2. **کاربر نابینا** وقتی اپ را باز می‌کند، اپ **خودکار تشخیص می‌دهد الان کجا هست**
   (با مقایسه تصویر دوربین با keyframe های ذخیره‌شده، مثل اینکه به اطراف نگاه می‌کند).
3. کاربر فقط می‌گوید «نانوایی» (یا هر مقصدی که قبلاً اسکن شده) — سیستم
   با **هدایت صوتی گام‌به‌گام فارسی** + هشدارهای لرزشی + هشدار موانع زنده
   (خودرو در حال حرکت، عابر، مانع تازه) او را دقیق به مقصد می‌رساند.

در فازهای بعدی می‌تواند روی عینک هوشمند هم اجرا شود.

---

## ✨ قابلیت‌های کلیدی

- 🎤 **کنترل کامل صوتی فارسی** — بدون نیاز به لمس صفحه
- 📍 **تشخیص خودکار مکان** — نیازی نیست کاربر بگوید کجاست
- 🗺 **ضبط مسیر با اسکن هدایت‌شده** — اپ خودش به همراه می‌گوید کجا بچرخد
  و چگونه اسکن کند تا نقشه کامل شود
- 🚧 **هشدار لحظه‌ای موانع** با YOLOv8n روی دستگاه (آفلاین): خودرو،
  موتور، پله، چاله، تیر، عابر، دوچرخه، علامت توقف و…
- 🧭 **هدایت دقیق مسیر** با ترکیب دوربین (VPR) + IMU + GPS
- 🚨 **دکمه SOS** و ردیابی زنده برای همراه
- 🧑‍🤝‍🧑 **پنل وب همراه** — برای تماشای موقعیت زنده، آپلود ویدیوی مسیر
  از کامپیوتر، ویرایش نقاط خطر
- 🔋 **تمام پردازش روی دستگاه** (آفلاین، بدون هزینه اینترنت، حفظ حریم خصوصی)

---

## 🏗 وضعیت پروژه

**در حال توسعه فاز ۱ (MVP)** — کد اسکلت کامل نوشته شده، هنوز باید مدل و تست میدانی انجام شود.

| ماژول | وضعیت |
|-------|-------|
| معماری ۷ لایه‌ای (Vision/Control/Localization/Narrator/Navigation/Mapping/Sensors) | ✅ کامل |
| CameraX + مجوزها + سرویس Foreground | ✅ کامل |
| تشخیص موانع YOLOv8n (اسکلت TFLite) | ✅ کامل (نیاز به دانلود مدل) |
| Policy Engine تولید هشدار فارسی با اولویت و cooldown | ✅ کامل |
| **لایه کنترل حرکتی** (Pure Pursuit + Stanley + Speed PID + ردیاب آلفا-بتا + TTC + پیش‌بینی موانع + گریز اضطراری) | ✅ کامل و تست‌شده |
| TTS فارسی روی دستگاه + لرزش تفاضلی چپ/راست | ✅ کامل |
| خروجی سریال موتور برای کیت چرخ‌دار/واکر | ✅ کامل (پروتکل پایه) |
| تشخیص خودکار مکان (Global Localizer با VPR) | ✅ اسکلت (در انتظار مدل CosPlace) |
| مربی اسکن هدایت‌شده (Guided Scan Coach) | ✅ منطق (اتصال به UI باقی مانده) |
| تشخیص گفتار فارسی (STT) | ✅ از API سیستم (به Whisper فاین‌تیون فارسی ارتقا می‌یابد) |
| درک گفتار مقصد (DestinationRouter با گراف مکان‌ها) | ✅ کامل |
| Room DB برای ذخیره نقشه‌ها و مسیرها | ✅ کامل |
| بکند FastAPI + WebSocket + پنل وب همراه | ✅ کامل |
| **دمو تحت وب با وب‌کم** (BEV زنده + کنترل Pure Pursuit + هاپتیک + TTS مرورگر) | ✅ کامل، از `/web-demo/` |
| شبیه‌ساز پایتون با Bird's-Eye View | ✅ کامل (قابل اجرا روی ویدیوی واقعی) |
| دیتاست موانع ایرانی (جوب، موتور پارک شده، چاله، لمبرک…) | ⬜ باید جمع‌آوری شود |
| فاین‌تیون مدل YOLO برای موانع خاص ایران | ⬜ بعد از جمع‌آوری دیتاست |
| تست میدانی با کاربران نابینا | ⬜ انتهای فاز ۱ |

---

## 📁 ساختار مخزن

```
Hoshbina/
├── app/                         # اپ اندروید (Kotlin)
│   ├── build.gradle.kts
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/models/       # فایل‌های TFLite (یولو، CosPlace، Whisper)
│       └── java/ir/hoshbina/
│           ├── ai/              # YOLO، تشخیص موانع، تخمین فاصله
│           ├── camera/          # مدیریت CameraX
│           ├── data/            # Room DB (Route, Keyframe)
│           ├── localization/    # تطبیق بصری مکان (VPR, GlobalLocalizer)
│           ├── mapping/         # ساخت نقشه ۳بعدی، PlaceGraph
│           ├── narrator/        # Policy Engine + هدایت صوتی
│           ├── navigation/      # RouteNavigator + NavigationService
│           ├── route_recorder/  # RouteRecorder (GPS keyframe ها)
│           ├── scan/            # GuidedScanCoach + DestinationRouter
│           ├── sensors/         # LocationTracker, HeadingTracker
│           ├── ui/              # MainActivity + HomeViewModel
│           └── voice/           # TTS فارسی + Haptic
├── backend/                     # بکند پایتون + پنل وب همراه
│   ├── app/
│   │   ├── api/                 # REST + WebSocket endpoints
│   │   ├── core/                # تنظیمات
│   │   ├── models/              # مدل‌های SQLAlchemy
│   │   └── static/              # پنل وب HTML/JS
│   ├── requirements.txt
│   ├── run.sh
│   └── static/
│       ├── index.html           # پنل همراه
│       └── web-demo/            # دمو زنده وب (کپی از پوشه web-demo)
├── web-demo/                    # دمو مرورگر با وب‌کم (HTML/JS خالص، بدون نیاز به ساخت)
│   ├── index.html
│   └── js/ (trajectory, controllers, perception, narrator, app)
├── control/                     # پایتون: کنترل حرکت (مرجع منطق — پورت شده به اندروید/JS)
│   ├── trajectory.py, controller.py
│   ├── lateral/ (pure_pursuit, stanley, fused_steering)
│   ├── longitudinal/speed_pid.py
│   ├── prediction/ (obstacle_predictor, ego_motion)
│   ├── safety/collision_check.py
│   └── actuators/ (haptic_steering, serial_motor)
├── simulator/                   # شبیه‌ساز پایتون برای توسعه سریع
│   ├── simulate.py              # ورودی ویدیو/وب‌کم + Bird's-Eye View
│   ├── demo.py                  # دموی سبک بدون نیاز به مدل
│   └── requirements.txt
├── scripts/
│   └── download_model.py        # دانلود و تبدیل YOLOv8n به TFLite
└── docs/
    ├── feasibility-report.md
    └── architecture/
        ├── 01-overview.md
        ├── 02-3d-vision-architecture.md  ⭐ توصیف کامل سیستم
        └── 03-development-roadmap.md
```

---

## 🚀 شروع توسعه

### پیش‌نیازها
- Android Studio Hedgehog یا بالاتر
- JDK 17
- Python 3.10+ (برای بکند و شبیه‌ساز)
- (اختیاری) یک گوشی اندروید واقعی — امولاتور دوربین واقعی ندارد

### ۱. آماده‌سازی مدل تشخیص

```bash
cd scripts
pip install ultralytics tensorflow
python download_model.py
# خروجی: app/src/main/assets/models/yolov8n_hoshbina.tflite
```

تا زمان آماده شدن مدل، اپ به صورت **دمو بدون مدل** هم اجرا می‌شود و
می‌توانید جریان ضبط مسیر GPS-پایه و رابط کاربری را تست کنید.

### ۲. باز کردن پروژه در Android Studio
- `File → Open` → پوشه `Hoshbina`
- صبر کنید Gradle sync شود
- روی گوشی توسعه‌دهنده Run کنید

### ۳. اجرای بکند، پنل همراه و دمو زنده وب

```bash
cd backend
./run.sh
# پنل همراه (برای نظارت همراه):  http://localhost:8000/panel
# 🎥 دمو زنده با وب‌کم:         http://localhost:8000/web-demo/
# مستندات خودکار API:          http://localhost:8000/docs
```

دمو وب از وب‌کم مرورگر به عنوان دوربین استفاده می‌کند و BEV (نمای بالای پرنده)،
فرمان پویا، TTC (زمان تا برخورد)، سطح احتیاط و هدایت صوتی فارسی را زنده نمایش می‌دهد —
می‌توانید با کشیدن یک مسیر polyline روی تصویر، هدایت با Pure Pursuit+Stanley را امتحان کنید.

### ۴. اجرای شبیه‌ساز (بدون نیاز به اندروید)

```bash
cd simulator
pip install -r requirements.txt
# اجرای دمو سبک (تشخیص رنگ برای امتحان):
python demo.py --camera 0
# اجرای واقعی با YOLOv8n روی یک فایل ویدیو:
python simulate.py --video my_test_walk.mp4 --record
```

---

## 🧠 معماری ماژولار اندروید

```
MainActivity / HomeViewModel ─── View (UI + صدا + لرزش)
       │
       ├──► GlobalLocalizer ←── VisualPlaceRecognizer (CosPlace)
       │       │
       │       └── وقتی مکان پیدا شد → Ask Destination
       │
       ├──► DestinationRouter (فهم گفتار مقصد + تطبیق با PlaceGraph)
       │
       ├──► NavigationService (Foreground)
       │       ├── LocationTracker (GPS)
       │       ├── HeadingTracker (IMU/قطب‌نما)
       │       ├── CameraManager + FrameAnalyzer (هر فریم)
       │       │       └── YoloObstacleDetector (TFLite)
       │       ├── RouteNavigator (روی نقشه keyframe ها)
       │       └── Narrator (Narrator ─► PolicyEngine ─► TTS/Haptic)
       │
       └──► Scan Mode (ضبط مسیر)
               ├── MapBuilder3D (ARCore + depth + keyframes)
               └── GuidedScanCoach (به همراه می‌گوید چه کند)
```

همه ماژول‌ها بدون کد تودرتو به هم وصل شده‌اند تا بتوانیم بخش‌های مختلف
مثل مدل تشخیص یا Policy Engine را به راحتی ارتقا دهیم.

---

## 🛣 نقشه راه

اسپرینت‌های دقیق در `docs/architecture/03-development-roadmap.md` آمده‌اند، خلاصه:

- **اسپرینت ۲ (اکنون)**: آماده کردن مدل، بازبینی جریان UI، تست بیلد روی گوشی
- **اسپرینت ۳**: ضبط مسیر با GPS + هدایت گام‌به‌گام ساده
- **اسپرینت ۴**: ترکیب تشخیص موانع با هدایت مسیر، تست باتری
- **اسپرینت ۵**: ARCore + نقشه‌برداری سه‌بعدی + VPR دقیق
- **اسپرینت ۶**: جمع‌آوری دیتاست ایرانی، فاین‌تیون مدل، تست میدانی با کاربران
- **فاز ۲**: عینک هوشمند، bone conduction، درک گفتار آفلاین کامل با Whisper

---

## ⚠ نکته ایمنی مهم

این ابزار **جای عصای سفید، سگ راهنما، یا قضاوت جهت‌یابی کاربر را نمی‌گیرد**.
در فاز بتا، استفاده باید در محیط‌های کنترل‌شده و با حضور همراه باشد.
سیاست اصلی سیستم **محافظه‌کارانه** است: وقتی از چیزی مطمئن نیست بگوید
«نمی‌توانم ببینم، احتیاط کنید»، هرگز دستور بدون اطمینان به حرکت ندهد.

---

## 📜 مجوز

کد در حال حاضر خصوصی است (برای توسعه تیمی). پس از رسیدن به نسخه پایدار
منبع‌باز خواهد شد.
