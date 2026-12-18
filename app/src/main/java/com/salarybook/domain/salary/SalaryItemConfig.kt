package com.salarybook.domain.salary

/**
 * 薪资模式中可统一配置的工资项目。
 *
 * 只保留现实生活中工资条常见的项目：
 * - 固定月薪 / 底薪+加班费 / 时薪 / 日薪：奖金、补贴、夜班时长、扣款
 * - 计件、业务提成岗位：再按需开启计件数量、提成基数、直接提成
 *
 * 已移除容易造成混淆且现实中很少单独填写的项目：
 * - 「计薪单位」：属于高级折算参数，普通记账不需要每天填写
 * - 「夜班补贴」：与薪资模式里的「夜班每小时补贴 × 夜班时长」重复
 * 旧数据仍完整保留，只是不再显示配置入口。
 *
 * 存储约定（WorkProfileEntity.enabledSalaryItems）：
 * - 空字符串：全部启用（兼容旧数据）
 * - "-"：全部停用
 * - 其余：逗号分隔的 key 列表
 */
data class SalaryItemMeta(
    val key: String,
    val label: String,
    val description: String = ""
)

object SalaryItemConfig {

    val BUILT_IN: List<SalaryItemMeta> = listOf(
        SalaryItemMeta(
            key = "bonus",
            label = "奖金",
            description = "全勤奖、绩效奖、年终奖等"
        ),
        SalaryItemMeta(
            key = "allowance",
            label = "补贴",
            description = "餐补、交通补、高温补贴等"
        ),
        SalaryItemMeta(
            key = "nightHours",
            label = "夜班时长",
            description = "填写夜班小时数，按薪资模式里的夜班每小时补贴自动计算"
        ),
        SalaryItemMeta(
            key = "deduction",
            label = "扣款",
            description = "迟到、早退、罚款、工作失误扣款等"
        ),
        SalaryItemMeta(
            key = "pieceCount",
            label = "计件数量",
            description = "按件计酬岗位填写当天产量，按计件单价自动计算"
        ),
        SalaryItemMeta(
            key = "commissionBase",
            label = "提成基数",
            description = "按比例提成岗位填写销售额或业务基数"
        ),
        SalaryItemMeta(
            key = "commissionPay",
            label = "直接提成",
            description = "直接填写当天提成金额，与提成基数二选一即可"
        )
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

    /** 按薪资模式给出内置项目的建议说明。 */
    fun recommendationFor(salaryType: String): String = when (salaryType) {
        "MONTHLY" ->
            "固定月薪制建议保留：奖金、补贴、扣款；有夜班再开启夜班时长。加班费已按工作时段自动计算。"
        "BASE_OVERTIME" ->
            "底薪 + 加班费模式建议保留：奖金、补贴、夜班时长、扣款；加班费按工作时段自动计算，无需手填。"
        "HOURLY", "DAILY" ->
            "时薪/日薪模式建议保留：奖金、补贴、扣款；有夜班再开启夜班时长。"
        else ->
            "普通岗位保留奖金、补贴、扣款即可；计件或业务提成岗位再开启对应项目。"
    }
}