package com.salarybook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salarybook.domain.salary.SalaryItemConfig

/**
 * 工作档案中的「工资项目」统一配置：
 * - 内置项目：启用 / 停用
 * - 自定义收入、自定义扣款：列表式增删改查
 */
@Composable
fun SalaryItemEditor(
    enabledKeys: Set<String>,
    onEnabledKeysChange: (Set<String>) -> Unit,
    customIncomeNames: List<String>,
    onCustomIncomeNamesChange: (List<String>) -> Unit,
    customDeductionNames: List<String>,
    onCustomDeductionNamesChange: (List<String>) -> Unit,
    salaryType: String = ""
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "工资项目配置",
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )

        Text(
            "只需开启你这个岗位实际会发/会扣的项目，记工时页面会按这里的配置显示对应输入项。",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (salaryType.isNotBlank()) {
            Text(
                SalaryItemConfig.recommendationFor(salaryType),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Text(
            "内置项目",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        SalaryItemConfig.BUILT_IN.forEach { item ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp, end = 8.dp)
                ) {
                    Text(
                        item.label,
                        fontSize = 14.sp
                    )
                    if (item.description.isNotBlank()) {
                        Text(
                            item.description,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = item.key in enabledKeys,
                    onCheckedChange = { checked ->
                        onEnabledKeysChange(
                            if (checked) enabledKeys + item.key
                            else enabledKeys - item.key
                        )
                    }
                )
            }
        }

        HorizontalDivider()

        CustomNameListEditor(
            title = "自定义收入项目",
            placeholder = "例如：交通补助、餐费补助、全勤奖",
            names = customIncomeNames,
            onNamesChange = onCustomIncomeNamesChange
        )

        HorizontalDivider()

        CustomNameListEditor(
            title = "自定义扣款项目",
            placeholder = "例如：迟到扣款、餐费扣款、工服扣款",
            names = customDeductionNames,
            onNamesChange = onCustomDeductionNamesChange
        )
    }
}

@Composable
private fun CustomNameListEditor(
    title: String,
    placeholder: String,
    names: List<String>,
    onNamesChange: (List<String>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )

        if (names.isEmpty()) {
            Text(
                "暂无项目，点击下方按钮添加。",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        names.forEachIndexed { index, name ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { value ->
                        val updated = names.toMutableList()
                        updated[index] = value
                        onNamesChange(updated)
                    },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(placeholder, fontSize = 12.sp) }
                )

                TextButton(
                    onClick = {
                        val updated = names.toMutableList()
                        updated.removeAt(index)
                        onNamesChange(updated)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("删除")
                }
            }
        }

        TextButton(
            onClick = { onNamesChange(names + "") }
        ) {
            Text("+ 添加项目")
        }

        Spacer(Modifier.height(2.dp))
    }
}