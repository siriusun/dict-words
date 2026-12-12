package com.lexi.android.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class YoudaoExamplesTest {
    @Test fun readsOnlyMatchingChineseDictionaryDefinitions() {
        val response = Json.parseToJsonElement(
            """
            {"simple":{"word":[{"return-phrase":"abates","trs":[{"tr":[{"l":{"i":["其他词"]}}]}]}]},
             "ec":{"word":[{"return-phrase":{"l":{"i":"ABATE"}},"trs":[
                {"tr":[{"l":{"i":[" v. 减轻，减弱 ","v. 减轻，减弱","decrease"]}}]},
                {"tr":[{"l":{"i":["撤销"]}}]}
             ]}]}}
            """.trimIndent()
        ).jsonObject

        assertEquals("v. 减轻，减弱\n撤销", parseYoudaoDefinitions(response, "abate"))
        assertThrows(IllegalArgumentException::class.java) { parseYoudaoDefinitions(response, "storm") }
    }

    @Test fun readsBilingualExamplesAndRejectsTheWrongWord() {
        val response = Json.parseToJsonElement(
            """
            {"input":"lj:abate","blng_sents":{"sentence-pair":[
              {"sentence":" The storm began to abate. ","sentence-translation":"风暴开始减弱。","source":"示例"},
              {"sentence":"the storm began to abate."},
              {"sentence":" "}
            ]}}
            """.trimIndent()
        ).jsonObject

        assertEquals(listOf(Example("The storm began to abate.", "风暴开始减弱。", "示例")),
            parseYoudaoExamples(response, "abate"))
        assertThrows(IllegalArgumentException::class.java) { parseYoudaoExamples(response, "storm") }
        val missing = Json.parseToJsonElement("""{"input":"lj:abate"}""").jsonObject
        assertEquals(emptyList<Example>(), parseYoudaoExamples(missing, "abate"))
    }
}
