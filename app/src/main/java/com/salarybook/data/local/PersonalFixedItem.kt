package com.salarybook.data.local

/**
 * 个人档案中的自定义固定项目（每月固定收入 / 每月固定扣款）。
 */
data class PersonalFixedItem(
    val name: String = "",
    val amount: Double = 0.0
)

/**
 * 简单文本格式编解码，不依赖 Android org.json，便于单元测试与旧数据兼容：
 * 每行一项：名称|金额（名称中的竖线、反斜杠、换行会转义）。
 */
object PersonalFixedItemCodec {

    private const val EMPTY = "[]"

    fun decode(raw: String?): List<PersonalFixedItem> {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value == EMPTY) return emptyList()
        val merged = LinkedHashMap<String, Double>()
        value.split("\n").forEach { line ->
            if (line.isBlank()) return@forEach
            val idx = line.indexOf('|')
            if (idx <= 0) return@forEach
            val name = unescape(line.substring(0, idx)).trim()
            val amount = line.substring(idx + 1).trim().toDoubleOrNull()
            if (name.isNotEmpty() && amount != null && amount.isFinite()) {
                merged[name] = (merged[name] ?: 0.0) + amount
            }
        }
        return merged.map { (name, amount) -> PersonalFixedItem(name, amount) }
    }

    fun encode(items: List<PersonalFixedItem>): String {
        val lines = items.mapNotNull { item ->
            val name = item.name.trim()
            if (name.isEmpty() || !item.amount.isFinite()) null
            else "${escape(name)}|${item.amount}"
        }
        return if (lines.isEmpty()) EMPTY else lines.joinToString("\n")
    }

    private fun escape(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("|", "\\|")
            .replace("\n", "\\n")
            .replace("\r", "")
    }

    private fun unescape(value: String): String {
        val builder = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n' -> builder.append('\n')
                    '|' -> builder.append('|')
                    '\\' -> builder.append('\\')
                    else -> builder.append(next)
                }
                i += 2
            } else {
                builder.append(c)
                i++
            }
        }
        return builder.toString()
    }
}