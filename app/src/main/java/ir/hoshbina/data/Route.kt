package ir.hoshbina.data

import androidx.room.*
import java.util.UUID

/**
 * موجودیت مسیر. هر مسیر توسط یک فرد بینا یک بار ضبط می‌شود و سپس
 * کاربر نابینا می‌تواند آن را تکرار کند.
 */
@Entity(tableName = "routes")
data class Route(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val recordedBy: String = "",
    /** طول تقریبی مسیر به متر */
    val lengthMeters: Float = 0f,
    /** تعداد دفعاتی که کاربر با موفقیت این مسیر را پیموده */
    val successCount: Int = 0
)

/**
 * نقطه کلیدی در مسیر (Keyframe).
 * هنگام ضبط، هر چند متر یا در هر گردش یک Keyframe ثبت می‌شود که شامل:
 *  - موقعیت GPS
 *  - تصویر کوچک (thumbnail) از زاویه دید
 *  - دستور صوتی (اگر توسط ضبط‌کننده اضافه شده باشد)
 *  - توصیف ویژوال برای تطبیق در حین پیمایش
 */
@Entity(
    tableName = "keyframes",
    foreignKeys = [ForeignKey(
        entity = Route::class,
        parentColumns = ["id"],
        childColumns = ["routeId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("routeId"), Index("routeId", "sequence")]
)
data class Keyframe(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val routeId: String,
    val sequence: Int,
    val lat: Double,
    val lng: Double,
    /** جهت تقریبی که باید در این نقطه به آن سمت حرکت کرد (bearing) */
    val expectedHeading: Float = 0f,
    /** نوع نقطه: نقطه مسیر، گردش، هشدار، مقصد */
    val type: KeyframeType = KeyframeType.WAYPOINT,
    /** دستور صوتی که در این نقطه پخش می‌شود */
    val voiceInstruction: String = "",
    /** مسیر فایل thumbnail keyframe (برای VPR در فازهای بعد) */
    val imagePath: String? = null,
    /** امضای ویژوال برای matching (CosPlace/NetVLAD descriptor) */
    val visualDescriptor: ByteArray? = null,
    /** فاصله تا keyframe بعدی (متر) */
    val distanceToNext: Float = 0f
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Keyframe) return false
        return id == other.id
    }
    override fun hashCode(): Int = id.hashCode()
}

enum class KeyframeType {
    START,        // نقطه شروع
    WAYPOINT,     // نقطه میانی
    TURN_LEFT,
    TURN_RIGHT,
    CAUTION,      // نقطه هشدار (پلکان، جدول، چاله)
    CROSSWALK,    // خط عابر پیاده
    DESTINATION,  // مقصد
    ANNOTATION    // یادداشت صوتی همراه
}

@Dao
interface RouteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRoute(route: Route)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKeyframes(keyframes: List<Keyframe>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertKeyframe(keyframe: Keyframe)

    @Query("SELECT * FROM routes ORDER BY createdAt DESC")
    suspend fun getAllRoutes(): List<Route>

    @Query("SELECT * FROM routes WHERE id = :id")
    suspend fun getRoute(id: String): Route?

    @Query("SELECT * FROM keyframes WHERE routeId = :routeId ORDER BY sequence ASC")
    suspend fun getKeyframes(routeId: String): List<Keyframe>

    @Query("DELETE FROM routes WHERE id = :id")
    suspend fun deleteRoute(id: String)

    @Transaction
    suspend fun replaceKeyframes(routeId: String, keyframes: List<Keyframe>) {
        // در نسخه ساده: حذف و درج مجدد (برای production باید بهینه شود)
    }
}

@Database(
    entities = [Route::class, Keyframe::class],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : androidx.room.RoomDatabase() {
    abstract fun routeDao(): RouteDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: android.content.Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: androidx.room.Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "hoshbina.db"
                ).build().also { instance = it }
            }
    }
}
