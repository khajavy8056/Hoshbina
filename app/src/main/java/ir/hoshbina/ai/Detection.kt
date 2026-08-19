package ir.hoshbina.ai

/**
 * نتیجه یک فریم از تشخیص مانع.
 *
 * @property obstacleClass نوع مانع
 * @property confidence اطمینان مدل (۰ تا ۱)
 * @property boundingBox محل شیء در تصویر (نرمالایز شده ۰..۱)
 * @property estimatedDistanceMeters تخمین فاصله تقریبی (متر) - از اندازه bounding box
 * @property sector سمت مانع نسبت به کاربر (چپ/وسط/راست)
 */
data class Detection(
    val obstacleClass: ObstacleClass,
    val confidence: Float,
    val boundingBox: BoundingBox,
    val estimatedDistanceMeters: Float,
    val sector: Sector
) {
    enum class Sector { LEFT, CENTER, RIGHT }
}

data class BoundingBox(
    val left: Float,   // 0..1
    val top: Float,    // 0..1
    val right: Float,  // 0..1
    val bottom: Float  // 0..1
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val area: Float get() = width * height
}
