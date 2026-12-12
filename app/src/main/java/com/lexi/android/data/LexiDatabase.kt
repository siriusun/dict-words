package com.lexi.android.data

import android.content.Context
import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import com.lexi.android.core.sync.BackupMerger
import com.lexi.android.core.sync.MergeResult
import com.lexi.android.core.sync.SyncSnapshotCodec

@Entity(tableName = "word_entries")
data class WordRow(@PrimaryKey val word: String, val fetchedAt: Long, val payloadJson: String)

@Entity(tableName = "lookup_events")
data class HistoryRow(@PrimaryKey val id: String, val word: String, val at: Long, val payloadJson: String)

@Entity(tableName = "study_cards", primaryKeys = ["word", "kind"])
data class CardRow(val word: String, val kind: String, val addedAt: Long, val updatedAt: Long, val dueAt: Long, val payloadJson: String)

data class HistoryGroupRow(
    val word: String,
    @ColumnInfo(name = "latestAt") val latestAt: Long,
    @ColumnInfo(name = "firstAt") val firstAt: Long,
    @ColumnInfo(name = "queryCount") val queryCount: Int,
)

@Dao
interface LexiDao {
    @Query("SELECT * FROM word_entries WHERE word = :word") suspend fun word(word: String): WordRow?
    @Query("SELECT * FROM word_entries ORDER BY fetchedAt DESC") suspend fun words(): List<WordRow>
    @Query("SELECT * FROM lookup_events") suspend fun allHistory(): List<HistoryRow>
    @Query("SELECT * FROM lookup_events WHERE word = :word ORDER BY at DESC") suspend fun eventsForWord(word: String): List<HistoryRow>
    @Query("DELETE FROM lookup_events WHERE word = :word") suspend fun deleteHistoryForWord(word: String)
    @Query("DELETE FROM lookup_events WHERE id = :id") suspend fun deleteHistory(id: String)
    @Query("DELETE FROM study_cards WHERE word = :word AND kind = :kind") suspend fun deleteCard(word: String, kind: String)
    @Query("SELECT * FROM sync_deletions") suspend fun deletions(): List<SyncDeletion>
    @Query("SELECT * FROM sync_deletions WHERE kind = :kind AND target = :target")
    suspend fun deletion(kind: String, target: String): SyncDeletion?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putDeletions(rows: List<SyncDeletion>)
    @Query("SELECT * FROM lookup_events ORDER BY at DESC LIMIT :limit") suspend fun history(limit: Int = 100): List<HistoryRow>
    @Query("""
        SELECT word, MAX(at) AS latestAt, MIN(at) AS firstAt, COUNT(*) AS queryCount
        FROM lookup_events WHERE instr(word, lower(:filter)) > 0 GROUP BY word
        ORDER BY CASE WHEN :sort = '最早' THEN firstAt END ASC,
                 CASE WHEN :sort = '次数' THEN queryCount END DESC,
                 CASE WHEN :sort = '最近' THEN latestAt END DESC, word ASC
    """)
    suspend fun historyGroups(filter: String, sort: String): List<HistoryGroupRow>
    @Query("SELECT * FROM study_cards WHERE kind = :kind ORDER BY addedAt") suspend fun cards(kind: String): List<CardRow>
    @Query("SELECT * FROM study_cards ORDER BY addedAt") fun observeCards(): kotlinx.coroutines.flow.Flow<List<CardRow>>
    @Query("SELECT * FROM study_cards WHERE word = :word AND kind = :kind") suspend fun card(word: String, kind: String): CardRow?
    @Query("SELECT * FROM study_cards WHERE word = :word") suspend fun cardsForWord(word: String): List<CardRow>
    @Query("DELETE FROM study_cards WHERE word = :word") suspend fun deleteCardsForWord(word: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWords(rows: List<WordRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putWord(row: WordRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putHistory(rows: List<HistoryRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putHistory(row: HistoryRow)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCards(rows: List<CardRow>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putCard(row: CardRow)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertFavorite(row: CardRow)
}

@Database(entities = [WordRow::class, HistoryRow::class, CardRow::class, SyncDeletion::class], version = 2, exportSchema = false)
abstract class LexiDatabase : RoomDatabase() {
    abstract fun dao(): LexiDao

    companion object {
        @Volatile private var instance: LexiDatabase? = null
        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE sync_deletions (
                        kind TEXT NOT NULL, target TEXT NOT NULL, at INTEGER NOT NULL,
                        deleted INTEGER NOT NULL, PRIMARY KEY(kind, target)
                    )
                """.trimIndent())
            }
        }
        fun get(context: Context): LexiDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context, LexiDatabase::class.java, "lexi.db")
                .addMigrations(migration1To2).build().also { instance = it }
        }
    }
}

class BackupRepository(private val database: LexiDatabase) {
    private val dao = database.dao()

    suspend fun updateWord(word: String, update: (WordEntry) -> WordEntry): WordEntry = database.withTransaction {
        val current = dao.word(word)?.let { BackupCodec.decodeWord(it.payloadJson) }
            ?: error("词条已删除，请重新查询")
        val updated = update(current)
        if (updated != current) dao.putWord(WordRow(word, updated.fetchedAt, BackupCodec.encodeWord(updated)))
        updated
    }

    suspend fun import(backup: LexiBackup, retention: Double): MergeResult = database.withTransaction {
        val current = snapshot()
        val merged = BackupMerger.merge(current, backup, retention)
        BackupCodec.parse(BackupCodec.encode(merged.backup))
        write(merged.backup, current)
        merged
    }

    suspend fun commitSync(backup: LexiBackup, expectedLocal: String) = database.withTransaction {
        val current = snapshot()
        require(SyncSnapshotCodec.encode(current) == expectedLocal) { "同步期间本机数据已变化，未写入本机，请重新同步" }
        write(backup, current)
    }

    suspend fun readSnapshot(): LexiBackup = database.withTransaction { snapshot() }

    suspend fun exportEncoded(settings: JsonObject? = null): String {
        val backup = readSnapshot().copy(settings = settings, exportedAt = java.time.Instant.now().toString())
        return BackupCodec.encode(backup).also { BackupCodec.parse(it) }
    }

    private suspend fun snapshot() = LexiBackup(
        schemaVersion = 3,
        words = dao.words().map { BackupCodec.decodeWord(it.payloadJson) },
        history = dao.allHistory().map { BackupCodec.decodeHistory(it.payloadJson) },
        book = dao.cards("study").map { BackupCodec.decodeCard(it.payloadJson) },
        recall = dao.cards("recall").map { BackupCodec.decodeCard(it.payloadJson) },
        deletions = dao.deletions(),
    )

    private suspend fun write(backup: LexiBackup, previous: LexiBackup) {
        val historyIds = backup.history.mapTo(hashSetOf()) { it.id }
        val studyWords = backup.book.mapTo(hashSetOf()) { it.word }
        val recallWords = backup.recall.mapTo(hashSetOf()) { it.word }
        previous.history.filter { it.id !in historyIds }.forEach { dao.deleteHistory(it.id) }
        previous.book.filter { it.word !in studyWords }.forEach { dao.deleteCard(it.word, "study") }
        previous.recall.filter { it.word !in recallWords }.forEach { dao.deleteCard(it.word, "recall") }
        val priorDeletions = previous.deletions.associateBy { it.kind to it.target }
        dao.putDeletions(backup.deletions.filter { priorDeletions[it.kind to it.target] != it })
        val words = backup.words.changedFrom(previous.words, WordEntry::word)
        val history = backup.history.changedFrom(previous.history, HistoryEvent::id)
        val study = backup.book.changedFrom(previous.book, StudyCard::word)
        val recall = backup.recall.changedFrom(previous.recall, StudyCard::word)
        if (words.isNotEmpty()) dao.putWords(words.map { WordRow(it.word, it.fetchedAt, BackupCodec.encodeWord(it)) })
        if (history.isNotEmpty()) dao.putHistory(history.map { HistoryRow(it.id, it.word, it.at, BackupCodec.encodeHistory(it)) })
        if (study.isNotEmpty() || recall.isNotEmpty()) {
            dao.putCards(study.map { CardRow(it.word, "study", it.addedAt, it.updatedAt, it.dueAt, BackupCodec.encodeCard(it)) } +
                recall.map { CardRow(it.word, "recall", it.addedAt, it.updatedAt, it.dueAt, BackupCodec.encodeCard(it)) })
        }
    }

    private fun <T> List<T>.changedFrom(previous: List<T>, key: (T) -> String): List<T> {
        val before = previous.associateBy(key)
        return filter { before[key(it)] != it }
    }
}

class ReviewRepository(private val database: LexiDatabase) {
    private val dao = database.dao()

    suspend fun addFavorite(word: String) = database.withTransaction {
        val now = dao.nextDeletionTime("favorite", word)
        val card = BackupCodec.newCard(word, now)
        dao.insertFavorite(CardRow(word, "study", now, now, now, BackupCodec.encodeCard(card)))
    }

    suspend fun save(old: CardRow, updated: CardRow) = database.withTransaction {
        val current = dao.card(old.word, old.kind)
        if (current == null) {
            require(old.kind == "recall" && old.payloadJson == BackupCodec.encodeCard(BackupCodec.newCard(old.word, old.addedAt))) {
                "这张卡已在其他位置更新，请重新载入"
            }
        } else require(current.payloadJson == old.payloadJson) { "这张卡已在其他位置更新，请重新载入" }
        dao.putCard(updated)
    }

    suspend fun undo(graded: CardRow, previous: CardRow) = database.withTransaction {
        val current = dao.card(graded.word, graded.kind)
        require(current?.payloadJson == graded.payloadJson) { "这张卡已更新，无法撤销旧评分" }
        dao.putCard(previous)
    }

    suspend fun cancelFavorite(word: String): List<CardRow> = database.withTransaction {
        val previous = dao.cardsForWord(word)
        if (previous.isNotEmpty()) dao.recordDeletions("favorite", listOf(word), true)
        dao.deleteCardsForWord(word)
        previous
    }

    suspend fun restoreFavorite(rows: List<CardRow>) = database.withTransaction {
        for (word in rows.map { it.word }.distinct()) {
            require(dao.cardsForWord(word).isEmpty()) { "收藏已恢复或更新，无法覆盖现有进度" }
        }
        dao.recordDeletions("favorite", rows.map { it.word }.distinct(), false)
        dao.putCards(rows)
    }
}

class HistoryRepository(private val database: LexiDatabase) {
    private val dao = database.dao()

    suspend fun deleteWord(word: String): List<HistoryRow> = database.withTransaction {
        val previous = dao.eventsForWord(word)
        dao.recordDeletions("history", previous.map { it.id }, true)
        dao.deleteHistoryForWord(word)
        previous
    }

    suspend fun restore(events: List<HistoryRow>) = database.withTransaction {
        dao.recordDeletions("history", events.map { it.id }, false)
        dao.putHistory(events)
    }
}

private suspend fun LexiDao.nextDeletionTime(kind: String, target: String): Long =
    maxOf(System.currentTimeMillis(), (deletion(kind, target)?.at ?: 0L) + 1)

private suspend fun LexiDao.recordDeletions(kind: String, targets: List<String>, deleted: Boolean) {
    putDeletions(targets.map { SyncDeletion(kind, it, nextDeletionTime(kind, it), deleted) })
}
