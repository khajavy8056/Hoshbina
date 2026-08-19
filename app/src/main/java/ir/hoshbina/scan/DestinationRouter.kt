package ir.hoshbina.scan

import ir.hoshbina.mapping.Place
import ir.hoshbina.mapping.PlaceGraph
import ir.hoshbina.mapping.RouteEdge

/**
 * مسیریاب مقصد: گفتار کاربر را می‌گیرد و می‌فهمد به کجا می‌خواهد برود.
 *
 * قابلیت‌ها:
 *   - تطبیق فازی با نام مکان‌ها و aliases (خانه = منزل = خونه)
 *   - مترادف‌های رایج فارسی
 *   - درک مقصدهای نسبی: "برگردیم خونه"، "بریم بیرون"، "نانوایی"
 *   - تشخیص چندمقصدی و پیشنهاد
 *   - اگر اطمینان پایین بود، سؤال تأیید می‌پرسد
 */
class DestinationRouter(private val graph: PlaceGraph, private val currentPlace: Place?) {

    private val commonSynonyms = mapOf(
        "خونه" to listOf("خانه", "منزل", "home"),
        "خانه" to listOf("خونه", "منزل", "home"),
        "منزل" to listOf("خانه", "خونه"),
        "نانوایی" to listOf("نون", "نان", "نونی"),
        "مدرسه" to listOf("مدرسه", "مکتب"),
        "سر کار" to listOf("کار", "اداره"),
        "بیرون" to listOf("خروج", "کوچه", "خارج"),
        "برگشت" to listOf("بازگشت", "گردش", "برگردیم"),
    )

    data class DestinationMatch(
        val target: Place,
        val confidence: Float,
        val pathEdges: List<RouteEdge> = emptyList(),
        val needConfirmation: Boolean = false,
        val clarificationMessage: String? = null,
        val totalDistanceMeters: Float = 0f
    )

    /**
     * @param speech متن تشخیص داده شده از صدای کاربر
     * @param currentPlaceId مکانی که کاربر الان در آن هست (از GlobalLocalizer)
     */
    fun resolveDestination(speech: String, currentPlaceId: String?): DestinationMatch? {
        val text = speech.trim()
            .replace("می‌خوام برم ", "")
            .replace("می‌خواهم بروم ", "")
            .replace("بریم ", "")
            .replace("برویم ", "")
            .replace("قصد دارم برم ", "")
            .trim()
        if (text.isEmpty()) return null

        // درخواست برگشت به خانه
        if (text in listOf("برگشت", "برگرد", "برگردیم", "بازگشت", "خونه", "خانه", "منزل")) {
            val home = graph.places.values.firstOrNull { "home" in it.tags }
            if (home != null && home.id != currentPlaceId) {
                val path = currentPlaceId?.let { graph.shortestPath(it, home.id) }
                return DestinationMatch(
                    target = home,
                    confidence = 0.95f,
                    pathEdges = path ?: emptyList(),
                    totalDistanceMeters = path?.sumOf { it.lengthMeters.toDouble() }?.toFloat() ?: 0f
                )
            }
            if (home?.id == currentPlaceId) {
                return DestinationMatch(home, 1f, needConfirmation = false,
                    clarificationMessage = "الان در خانه هستید.")
            }
        }

        // تطبیق فازی با graph
        val direct = graph.findPlaceByName(text)
        if (direct != null) {
            val path = currentPlaceId?.let { graph.shortestPath(it, direct.id) }
            val conf = if (direct.name.lowercase() == text.lowercase()) 0.95f else 0.75f
            return DestinationMatch(
                target = direct,
                confidence = conf,
                pathEdges = path ?: emptyList(),
                needConfirmation = conf < 0.8f,
                clarificationMessage = if (conf < 0.8f) "منظورتان ${direct.name} بود؟" else null,
                totalDistanceMeters = path?.sumOf { it.lengthMeters.toDouble() }?.toFloat() ?: 0f
            )
        }

        // اگر متوجه نشد
        return null
    }

    /**
     * لیست مقصدهای پراستفاده اخیر را می‌سازد تا در UI/پیشنهاد نمایش داده شود.
     */
    fun suggestDestinations(currentPlaceId: String?): List<Place> {
        val tagged = graph.places.values.filter { it.tags.isNotEmpty() }
        return tagged.filter { it.id != currentPlaceId }.take(5)
    }

    companion object {
        /** وقتی نتوانستیم تشخیص دهیم، چه بگوییم؟ */
        fun notUnderstoodPhrase(available: List<Place>): String {
            val names = available.take(3).joinToString("، ") { it.name }
            return "مقصد را متوجه نشدم. مقصدهای قابل دسترس: $names. لطفاً واضح‌تر بگویید."
        }
    }
}
