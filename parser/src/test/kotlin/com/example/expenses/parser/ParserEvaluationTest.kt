package com.example.expenses.parser

import java.io.File
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue

class ParserEvaluationTest {
    @Test fun evaluateFictionalSamples() {
        val lines = requireNotNull(javaClass.getResource("/fictional-messages.tsv")).readText().lines().drop(1).filter { it.isNotBlank() }
        evaluate(lines, "fictional", "Fictional fixtures only.")
    }

    @Test fun evaluatePrivateSamplesWhenProvided() {
        val path = System.getenv("PARSER_EVALUATION_FILE")
        assumeTrue(!path.isNullOrBlank())
        val file = File(requireNotNull(path))
        require(file.isFile) { "Private evaluation file not found" }
        evaluate(file.readLines().drop(1).filter { it.isNotBlank() }, "private", "Private samples. No message text is included.")
    }

    private fun evaluate(lines: List<String>, name: String, description: String) {
        val parser = MessageParser()
        val fields = listOf("amount", "direction", "type", "merchant", "reference", "account", "date", "balance")
        val report = StringBuilder("$description Each wrong value counts as a false positive and false negative.\n")
        for ((split, rows) in lines.map { it.split('\t') }.groupBy { it[0] }) {
            require(split in setOf("train", "heldout")) { "Use train or heldout for the split" }
            require(rows.all { it.size == 11 }) { "Each row must contain 11 TSV columns" }
            val counts = fields.associateWith { IntArray(3) }
            var correctAmountAndDirection = 0
            var expectedTransactions = 0
            for (row in rows) {
                val tx = parser.parse(row[2], row[1]) as? ParseResult.Transaction
                if (row[3].isNotBlank() && row[4].isNotBlank()) {
                    expectedTransactions++
                    if (tx != null && tx.amountPaise.toString() == row[3] && tx.direction.name == row[4]) correctAmountAndDirection++
                }
                val actual = listOf(tx?.amountPaise?.toString(), tx?.direction?.name, tx?.type, tx?.merchant,
                    tx?.reference, tx?.accountLastDigits, tx?.date?.toString(), tx?.balancePaise?.toString())
                fields.forEachIndexed { index, field ->
                    val expected = row[index + 3].takeIf { it.isNotBlank() }
                    val got = actual[index]?.takeIf { it.isNotBlank() }
                    val c = counts.getValue(field)
                    if (got == expected && got != null) c[0]++
                    else if (got != expected) {
                        if (got != null) c[1]++
                        if (expected != null) c[2]++
                    }
                }
            }
            report.appendLine("$split: ${rows.size} messages")
            report.appendLine("  correct amount and direction: $correctAmountAndDirection/$expectedTransactions")
            counts.forEach { (field, c) ->
                val precision = if (c[0] + c[1] == 0) "n/a" else "%.3f".format(java.util.Locale.US, c[0].toDouble() / (c[0] + c[1]))
                val recall = if (c[0] + c[2] == 0) "n/a" else "%.3f".format(java.util.Locale.US, c[0].toDouble() / (c[0] + c[2]))
                report.appendLine("  $field precision=$precision recall=$recall TP=${c[0]} FP=${c[1]} FN=${c[2]}")
            }
        }
        val out = File("build/reports/parser-evaluation-$name.txt")
        out.parentFile.mkdirs()
        out.writeText(report.toString())
        assertTrue(lines.isNotEmpty())
    }
}
