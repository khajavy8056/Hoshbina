#!/usr/bin/env python3
"""
اسکریپت دانلود و تبدیل مدل YOLOv8n به فرمت TFLite برای استفاده در اپ اندروید.

مراحل:
  1. دانلود مدل YOLOv8n از Ultralytics (با pip نصب می‌شود).
  2. خروجی به فرمت .tflite (اندازه ورودی 640x640).
  3. کپی به app/src/main/assets/ تا در APK بسته‌بندی شود.

پیش‌نیازها:
  pip install ultralytics tensorflow

اجرای صحیح نیاز به اندکی RAM دارد (حدود 4-8 GB).
"""

import os
import sys
import shutil
from pathlib import Path


def main():
    try:
        from ultralytics import YOLO
    except ImportError:
        print("خطا: ultralytics نصب نیست. با دستور زیر نصب کنید:")
        print("    pip install ultralytics tensorflow")
        sys.exit(1)

    root = Path(__file__).resolve().parent.parent
    assets_dir = root / "app" / "src" / "main" / "assets" / "models"
    assets_dir.mkdir(parents=True, exist_ok=True)

    target_tflite = assets_dir / "yolov8n_hoshbina.tflite"
    target_metadata = assets_dir / "yolov8n_hoshbina_labels.txt"

    print("[۱/۳] بارگذاری مدل پایه YOLOv8n...")
    model = YOLO("yolov8n.pt")

    print("[۲/۳] صادرات به فرمت TFLite (int8 quantization ممکن است روی CPU طول بکشد)...")
    exported_path = model.export(format="tflite", imgsz=640, int8=False)
    # exported_path مسیری است که ultralytics خروجی می‌دهد (معمولاً yolov8n_saved_model/ یا .tflite)
    exported = Path(exported_path)
    if exported.is_dir():
        # داخل پوشه دنبال فایل .tflite می‌گردیم
        cands = list(exported.rglob("*.tflite"))
        if not cands:
            print(f"خطا: فایل tflite در {exported} پیدا نشد")
            sys.exit(1)
        tflite_file = cands[0]
    else:
        tflite_file = exported

    print(f"[۳/۳] کپی به {target_tflite} ...")
    shutil.copy(tflite_file, target_tflite)

    # ذخیره لیبل‌های COCO
    coco_labels = [
        "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck",
        "boat", "traffic light", "fire hydrant", "stop sign", "parking meter", "bench",
        "bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra",
        "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis",
        "snowboard", "sports ball", "kite", "baseball bat", "baseball glove", "skateboard",
        "surfboard", "tennis racket", "bottle", "wine glass", "cup", "fork", "knife",
        "spoon", "bowl", "banana", "apple", "sandwich", "orange", "broccoli", "carrot",
        "hot dog", "pizza", "donut", "cake", "chair", "couch", "potted plant", "bed",
        "dining table", "toilet", "tv", "laptop", "mouse", "remote", "keyboard",
        "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator", "book",
        "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush"
    ]
    with open(target_metadata, "w", encoding="utf-8") as f:
        f.write("\n".join(coco_labels))

    print(f"\n✅ مدل آماده شد: {target_tflite}")
    print(f"   لیبل‌ها: {target_metadata}")
    print(f"   حجم: {target_tflite.stat().st_size / (1024*1024):.2f} MB")
    print("\nاکنون می‌توانید پروژه را در Android Studio بیلد کنید.")


if __name__ == "__main__":
    main()
