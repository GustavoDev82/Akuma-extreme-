package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tweak_snapshots")
data class TweakSnapshotEntity(
  @PrimaryKey val key: String, // "$tweakId::$pkgOrSystem"
  val tweakId: String,
  val pkg: String?,
  val previousValue: String,
  val paramsJson: String,
  val appliedAtMs: Long,
  val sessionScoped: Boolean,
)

@Entity(tableName = "audit_trail")
data class AuditTrailEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val tweakId: String,
  val pkg: String?,
  val action: String, // "apply", "revert", "watchdog_revert", "profile_apply", "auto_revert"
  val beforeValue: String,
  val afterValue: String,
  val outcome: String,
  val detail: String,
  val timestampMs: Long,
)

@Entity(tableName = "game_sessions")
data class GameSessionEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val pkg: String,
  val profileId: String,
  val startedAtMs: Long,
  val endedAtMs: Long?,
  val baselineRamFreeMb: Long,
  val baselineTempC: Double?,
  val baselineFps: Double?,
  val endRamFreeMb: Long?,
  val endTempC: Double?,
  val endFps: Double?,
  val verdict: String?,
)

@Entity(tableName = "shader_results")
data class ShaderResultEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val pkg: String,
  val startedAtMs: Long,
  val completedAtMs: Long,
  val cacheBeforeKb: Long?,
  val cacheAfterKb: Long?,
  val p95BeforeMs: Double?,
  val p95AfterMs: Double?,
  val jankBefore: Int?,
  val jankAfter: Int?,
  val summary: String,
)

@Entity(tableName = "benchmark_runs")
data class BenchmarkEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val backend: String,
  val kotlinDurationNs: Long,
  val nativeDurationNs: Long?,
  val timestampMs: Long,
)

@Dao
interface AkumaDao {
  @Query("SELECT * FROM tweak_snapshots")
  suspend fun getAllSnapshots(): List<TweakSnapshotEntity>

  @Query("SELECT * FROM tweak_snapshots WHERE key = :key LIMIT 1")
  suspend fun getSnapshot(key: String): TweakSnapshotEntity?

  @Query("SELECT * FROM tweak_snapshots WHERE sessionScoped = 1")
  suspend fun getSessionSnapshots(): List<TweakSnapshotEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertSnapshot(entity: TweakSnapshotEntity)

  @Query("DELETE FROM tweak_snapshots WHERE key = :key")
  suspend fun deleteSnapshot(key: String)

  @Insert
  suspend fun insertAudit(entity: AuditTrailEntity)

  @Query("SELECT * FROM audit_trail ORDER BY timestampMs DESC LIMIT :limit")
  fun observeAudit(limit: Int = 100): Flow<List<AuditTrailEntity>>

  @Query("SELECT * FROM audit_trail ORDER BY timestampMs DESC LIMIT :limit")
  suspend fun getRecentAudit(limit: Int = 100): List<AuditTrailEntity>

  @Query("DELETE FROM audit_trail WHERE id NOT IN (SELECT id FROM audit_trail ORDER BY timestampMs DESC LIMIT :keep)")
  suspend fun pruneAudit(keep: Int = 300)

  @Insert
  suspend fun insertSession(entity: GameSessionEntity): Long

  @Query("UPDATE game_sessions SET endedAtMs = :endedAtMs, endRamFreeMb = :endRamFreeMb, endTempC = :endTempC, endFps = :endFps, verdict = :verdict WHERE id = :id")
  suspend fun finishSession(
    id: Long,
    endedAtMs: Long,
    endRamFreeMb: Long?,
    endTempC: Double?,
    endFps: Double?,
    verdict: String,
  )

  @Query("SELECT * FROM game_sessions ORDER BY startedAtMs DESC LIMIT 20")
  suspend fun getRecentSessions(): List<GameSessionEntity>

  @Insert
  suspend fun insertShaderResult(entity: ShaderResultEntity)

  @Query("SELECT * FROM shader_results WHERE pkg = :pkg ORDER BY completedAtMs DESC LIMIT 10")
  suspend fun getShaderResults(pkg: String): List<ShaderResultEntity>

  @Insert
  suspend fun insertBenchmark(entity: BenchmarkEntity)

  @Query("SELECT * FROM benchmark_runs ORDER BY timestampMs DESC LIMIT 10")
  suspend fun getRecentBenchmarks(): List<BenchmarkEntity>
}

@Database(
  entities = [
    TweakSnapshotEntity::class,
    AuditTrailEntity::class,
    GameSessionEntity::class,
    ShaderResultEntity::class,
    BenchmarkEntity::class,
  ],
  version = 1,
  exportSchema = false,
)
abstract class AkumaDatabase : RoomDatabase() {
  abstract fun dao(): AkumaDao

  companion object {
    val MIGRATION_1_2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        // Reserved for future schema migrations
      }
    }

    @Volatile private var instance: AkumaDatabase? = null

    fun get(context: Context): AkumaDatabase {
      return instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
          context.applicationContext,
          AkumaDatabase::class.java,
          "akuma_extreme.db",
        ).build().also { instance = it }
      }
    }
  }
}
