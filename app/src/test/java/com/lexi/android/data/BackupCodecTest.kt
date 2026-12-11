package com.lexi.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    private val valid = """
        {"schemaVersion":3,"words":[{"word":"cat","fetchedAt":1760000000000,"phonetic":"/kat/","meanings":[{"partOfSpeech":"noun","definitions":[{"definition":"A small animal.","example":""}]}]}],"history":[],"book":[],"recall":[]}
    """.trimIndent()

    @Test fun parsesVersionThreeAndReportsCounts() {
        val preview = BackupCodec.parse(valid)
        assertEquals("1 个词条 · 0 条历史 · 0 张复习卡", preview.summary)
    }

    @Test fun readingAnOversizedDocumentStopsAtTheFirstByteOverTheLimit() {
        val limit = 32 * 1024 * 1024
        var bytesRead = 0
        val input = object : java.io.InputStream() {
            override fun read(): Int {
                bytesRead++
                return 0
            }

            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                bytesRead += length
                return length
            }
        }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.readBounded(input) }
        assertEquals(limit + 1, bytesRead)
    }

    @Test fun rejectsDanglingHistoryAndDuplicateWords() {
        val dangling = valid.replace("\"history\":[]", "\"history\":[{\"id\":\"12345678-1234-1234\",\"word\":\"dog\",\"at\":1760000000000}]")
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.parse(dangling) }
        val word = valid.substringAfter("\"words\":[").substringBefore("],\"history\"")
        val duplicate = valid.replace("\"words\":[$word]", "\"words\":[$word,$word]")
        assertThrows(IllegalArgumentException::class.java) {
            BackupCodec.parse(duplicate)
        }
    }

    @Test fun rejectsVersionThreeWithoutRecallArray() {
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.parse(valid.replace(",\"recall\":[]", "")) }
    }

    @Test fun freshCardProducesAValidVersionThreeBackup() {
        val card = BackupCodec.newCard("cat", 1760000000000)
        val backup = BackupCodec.parse(valid.replace("\"book\":[]", "\"book\":[${BackupCodec.encodeCard(card)}]"))
        assertEquals(1, backup.backup.book.size)
    }

    @Test fun migratesLegacyProgressBeforeVersionThreeExport() {
        val legacy = valid.replace("\"schemaVersion\":3", "\"schemaVersion\":1")
            .replace(",\"recall\":[]", "")
            .replace("\"book\":[]", "\"book\":[{\"word\":\"cat\",\"addedAt\":1760000000000,\"updatedAt\":1760000000000,\"dueAt\":1760086400000,\"stage\":1,\"reviews\":1,\"lastReviewedAt\":1760000000000,\"lastGrade\":\"good\"}]")
        val migrated = BackupCodec.parse(legacy).backup.book.single()
        assertEquals(2, migrated.fsrs?.get("state")?.toString()?.toInt())
        assertEquals(1, BackupCodec.parse(BackupCodec.encode(LexiBackup(3, BackupCodec.parse(valid).backup.words,
            emptyList(), listOf(migrated), emptyList()))).backup.book.size)
    }
}
