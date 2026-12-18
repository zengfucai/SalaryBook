package com.salarybook.domain.salary

/**
 * 工作档案中可统一配置的工资项目。
 *
 * 存储约定（WorkProfileEntity.enabledSalaryItems）：
 * - 空字符串：全部启用（兼容旧数据）
 * - "-"：全部停用
 * - 其余：逗号分隔的 key 列表
 */
data class SalaryItemMeta(
    val key: String,
    val label: String
)

object SalaryItemConfig {

    val BUILT_IN: List<SalaryItemMeta> = listOf(
        SalaryItemMeta("pieceCount", "计件数量"),
        SalaryItemMeta("commissionBase", "提成基数"),
        SalaryItemMeta("commissionPay", "手动提成"),
        SalaryItemMeta("bonus", "奖金"),
        SalaryItemMeta("allowance", "补贴"),
        SalaryItemMeta("nightHours", "夜班时长"),
        SalaryItemMeta("nightAllowance", "夜班补贴"),
        SalaryItemMeta("deduction", "扣款"),
        SalaryItemMeta("paidUnits", "计薪单位")
    )

    private const val ALL_DISABLED = "-"

    fun parseEnabled(raw: String?): Set<String> {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return BUILT_IN.map { it.key }.toSet()
        if (value == ALL_DISABLED) return emptySet()
        val validKeys = BUILT_IN.map { it.key }.toSet()
        return value.split(",").map { it.trim() }.filter { it in validKeys }.toSet()
    }

    fun serializeEnabled(enabledKeys: Set<String>): String {
        val validKeys = BUILT_IN.map { it.key }
        val ordered = validKeys.filter { it in enabledKeys }
        return when {
            ordered.isEmpty() -> ALL_DISABLED
            ordered.size == validKeys.size -> ""
            else -> ordered.joinToString(",")
        }
    }
}