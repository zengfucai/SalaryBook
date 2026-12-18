package com.salarybook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.salarybook.data.local.PersonalProfileEntity

@Composable
fun PersonalProfileDialog(
    profile: PersonalProfileEntity?,
    defaultName: String,
    onDismiss: () -> Unit,
    onSave: (PersonalProfileEntity) -> Unit
) {
    var name by remember(profile) { mutableStateOf(profile?.name ?: defaultName) }
    var jobTitle by remember(profile) { mutableStateOf(profile?.jobTitle ?: "") }
    var company by remember(profile) { mutableStateOf(profile?.company ?: "") }
    var socialSecurity by remember(profile) { mutableStateOf(fmt(profile?.socialSecurity)) }
    var housingFund by remember(profile) { mutableStateOf(fmt(profile?.housingFund)) }
    var annuity by remember(profile) { mutableStateOf(fmt(profile?.annuity)) }
    var otherDeduction by remember(profile) { mutableStateOf(fmt(profile?.otherDeduction)) }
    var fixedAllowance by remember(profile) { mutableStateOf(fmt(profile?.fixedAllowance)) }
    var fixedBonus by remember(profile) { mutableStateOf(fmt(profile?.fixedBonus)) }
    var notes by remember(profile) { mutableStateOf(profile?.notes ?: "") }
    var errorMessage by remember { mutableStateOf("") }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "编辑个人档案",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "个人信息",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )

                ProfileInput("姓名", name) { name = it }
                ProfileInput("工作岗位", jobTitle) { jobTitle = it }
                ProfileInput("公司名称", company) { company = it }

                HorizontalDivider()

                Text(
                    "每月固定扣款（个人承担部分）",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )

                ProfileInput("社保（元/月）", socialSecurity) { socialSecurity = it }
                ProfileInput("公积金（元/月）", housingFund) { housingFund = it }
                ProfileInput("年金（元/月）", annuity) { annuity = it }
                ProfileInput("其他固定扣款（元/月）", otherDeduction) { otherDeduction = it }

                HorizontalDivider()

                Text(
                    "每月固定收入",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )

                ProfileInput("固定补贴（元/月）", fixedAllowance) { fixedAllowance = it }
                ProfileInput("固定奖金（元/月）", fixedBonus) { fixedBonus = it }

                HorizontalDivider()

                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("备注", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("例如：工号、银行卡、考勤说明等", fontSize = 12.sp) }
                    )
                }

                Text(
                    "说明：固定扣款和固定收入会按所选月份自动计入工资条；实际工时产生的收入与扣款仍按每日记录汇总。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (errorMessage.isNotBlank()) {
                    Text(
                        errorMessage,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 12.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("取消")
                    }

                    Button(
                        onClick = {
                            val numbers = listOf(
                                socialSecurity, housingFund, annuity,
                                otherDeduction, fixedAllowance, fixedBonus
                            ).map { it.trim().ifBlank { "0" }.toDoubleOrNull() }

                            if (numbers.any { it == null || !it.isFinite() || it < 0.0 }) {
                                errorMessage = "金额必须填写有效的非负数字"
                                return@Button
                            }

                            onSave(
                                PersonalProfileEntity(
                                    id = 1L,
                                    name = name.trim(),
                                    jobTitle = jobTitle.trim(),
                                    company = company.trim(),
                                    socialSecurity = numbers[0]!!,
                                    housingFund = numbers[1]!!,
                                    annuity = numbers[2]!!,
                                    otherDeduction = numbers[3]!!,
                                    fixedAllowance = numbers[4]!!,
                                    fixedBonus = numbers[5]!!,
                                    notes = notes.trim(),
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("保存")
                    }
                }
            }
        }
    }
}

private fun fmt(value: Double?): String {
    if (value == null || value == 0.0) return "0"
    return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
}