package com.lexi.android.core.sync

import com.lexi.android.data.BackupCodec
import com.lexi.android.data.BackupRepository
import com.lexi.android.data.LexiBackup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

data class SyncResult(val summary: MergeSummary, val remoteSnapshots: Int, val cleanupPending: Boolean, val syncedContent: String)

object SyncSnapshotCodec {
    fun encode(backup: LexiBackup): String = BackupCodec.encode(
        backup.copy(
            schemaVersion = 3,
            words = backup.words.sortedBy { it.word },
            history = backup.history.sortedWith(compareByDescending<com.lexi.android.data.HistoryEvent> { it.at }.thenBy { it.id }),
            book = backup.book.sortedBy { it.word },
            recall = backup.recall.sortedBy { it.word },
            deletions = backup.deletions.sortedWith(compareBy({ it.kind }, { it.target })),
            settings = null,
            siteRules = null,
            exportedAt = null,
        ),
    )
}

class NutstoreSyncService(
    private val backupRepository: BackupRepository,
    private val credentialsStore: SyncCredentialsStore,
) {
    private val mutex = Mutex()

    suspend fun sync(config: SyncCredentials, retention: Double): SyncResult = withContext(Dispatchers.IO) {
        mutex.withLock {
        require(retention in setOf(0.85, 0.88, 0.9, 0.92, 0.95)) { "目标记得率无效" }
        ensureCurrent(config)
        val local = BackupCodec.parse(SyncSnapshotCodec.encode(backupRepository.readSnapshot())).backup
        val localContent = SyncSnapshotCodec.encode(local)
        val remote = NutstoreWebDav(config)
        val summary = MergeSummary()
        val legacy = remote.get(NutstoreWebDav.LEGACY_FILE)?.let(::parseRemote)
            ?: LexiBackup(3, emptyList(), emptyList(), emptyList())
        var remoteState: LexiBackup? = null
        var files = emptyList<String>()
        var previousContent: String? = null

        repeat(2) {
            if (remoteState != null) return@repeat
            val listed = remote.listSnapshots()
            var merged = legacy
            var missing = false
            var onlySnapshot: LexiBackup? = null
            for (filename in listed) {
                val text = remote.get(filename)
                if (text == null) {
                    missing = true
                    break
                }
                val snapshot = parseRemote(text)
                val result = BackupMerger.merge(merged, snapshot, retention)
                accumulate(summary, result.summary)
                merged = result.backup
                onlySnapshot = snapshot
            }
            if (!missing) {
                remoteState = merged
                files = listed
                if (listed.size == 1) previousContent = SyncSnapshotCodec.encode(requireNotNull(onlySnapshot))
            }
        }
        val cloud = remoteState ?: throw IllegalStateException("云端快照在读取期间发生变化，请重新同步")
        val localMerge = BackupMerger.merge(cloud, local, retention)
        val merged = BackupCodec.parse(SyncSnapshotCodec.encode(localMerge.backup)).backup
        accumulate(summary, localMerge.summary)
        val data = SyncSnapshotCodec.encode(merged)
        val upload = previousContent == null || data != previousContent
        if (upload) remote.putSnapshot("lexi-sync-snapshot-${UUID.randomUUID()}.json", data)

        ensureCurrent(config)
        val committed = backupRepository.commitSync(merged, localContent, retention)
        accumulate(summary, committed.summary)
        val lastSyncAt = System.currentTimeMillis()
        credentialsStore.markSynced(lastSyncAt)

        var cleanupPending = false
        if (upload) {
            for (filename in files) {
                if (!isCurrent(config)) {
                    cleanupPending = true
                    break
                }
                try {
                    remote.delete(filename)
                } catch (_: Exception) {
                    cleanupPending = true
                    break
                }
            }
        }
            SyncResult(summary, files.size, cleanupPending, data)
        }
    }

    private suspend fun isCurrent(expected: SyncCredentials): Boolean {
        val current = credentialsStore.credentials.first() ?: return false
        return current.account == expected.account && current.folder == expected.folder && current.password == expected.password
    }

    private suspend fun ensureCurrent(expected: SyncCredentials) {
        check(isCurrent(expected)) { "同步凭据已变化，请重新开始同步" }
    }

    private fun parseRemote(content: String): LexiBackup = BackupCodec.parse(content).backup

    private fun accumulate(target: MergeSummary, value: MergeSummary) {
        target.wordsAdded += value.wordsAdded
        target.historyAdded += value.historyAdded
        target.progressAdded += value.progressAdded
        target.progressReplayed += value.progressReplayed
        target.progressIncomplete += value.progressIncomplete
        target.progressUnchanged += value.progressUnchanged
        target.progressKeptNewer += value.progressKeptNewer
    }
}
