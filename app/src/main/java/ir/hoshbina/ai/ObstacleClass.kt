package ir.hoshbina.ai

/**
 * کلاس‌های مانعی که سیستم تشخیص می‌دهد.
 * در فاز MVP از کلاس‌های COCO که مستقیماً به مسیر عابر پیاده مربوطند استفاده می‌کنیم.
 * بعداً کلاس‌های مختص ایران (مثل جوب، جدول، موتور پارک‌شده) با مدل سفارشی اضافه می‌شوند.
 */
enum class ObstacleClass(
    val labelFa: String,
    val labelEn: String,
    val cocoId: Int,
    val urgency: Urgency,
    val minimumAlertDistanceMeters: Float,
    val description: String
) {
    // موانع بحرانی - باید فوراً هشدار دهند
    CAR("خودرو", "car", 2, Urgency.CRITICAL, 8f, "خودرو در مسیر"),
    TRUCK("کامیون", "truck", 5, Urgency.CRITICAL, 12f, "کامیون در مسیر"),
    BUS("اتوبوس", "bus", 5, Urgency.CRITICAL, 12f, "اتوبوس در مسیر"),
    MOTORCYCLE("موتورسیکلت", "motorcycle", 3, Urgency.HIGH, 5f, "موتورسیکلت در مسیر"),
    BICYCLE("دوچرخه", "bicycle", 1, Urgency.MEDIUM, 3f, "دوچرخه در مسیر"),
    PERSON("عابر", "person", 0, Urgency.MEDIUM, 3f, "عابر در مسیر"),

    // موانع ثابت خطرناک
    TRAFFIC_LIGHT("چراغ راهنمایی", "traffic light", 9, Urgency.INFO, 5f, "چراغ راهنمایی پیش رو"),
    STOP_SIGN("تابع توقف", "stop sign", 11, Urgency.HIGH, 6f, "تابع توقف پیش رو"),
    FIRE_HYDRANT("شیر آتش‌نشانی", "fire hydrant", 10, Urgency.MEDIUM, 2f, "مانع کنار مسیر"),
    BENCH("نیمکت", "bench", 56, Urgency.LOW, 2f, "نیمکت کنار مسیر"),
    POLE("تیر", "pole", 57, Urgency.HIGH, 2f, "تیر در مسیر"),

    // مواردی که بعداً با مدل سفارشی اضافه می‌شوند
    STAIRS("پله", "stairs", -1, Urgency.CRITICAL, 4f, "پله پیش رو"),
    CURB("جدول", "curb", -1, Urgency.HIGH, 2f, "جدول کنار مسیر"),
    POTHOLE("چاله", "pothole", -1, Urgency.HIGH, 3f, "چاله در مسیر"),
    DOOR("در", "door", -1, Urgency.MEDIUM, 3f, "در پیش رو"),
    CROSSWALK("خط عابر پیاده", "crosswalk", -1, Urgency.INFO, 8f, "رسیدید به خط عابر پیاده");

    enum class Urgency {
        INFO, LOW, MEDIUM, HIGH, CRITICAL
    }

    companion object {
        private val byCoco = values().filter { it.cocoId >= 0 }.associateBy { it.cocoId }
        fun fromCocoId(id: Int): ObstacleClass? = byCoco[id]

        /** کلاس‌هایی که در MVP فعال هستند */
        val MVP_ACTIVE: Set<ObstacleClass> = setOf(
            PERSON, CAR, MOTORCYCLE, BICYCLE, BUS, TRUCK,
            TRAFFIC_LIGHT, STOP_SIGN, FIRE_HYDRANT, POLE, BENCH
        )
    }
}
