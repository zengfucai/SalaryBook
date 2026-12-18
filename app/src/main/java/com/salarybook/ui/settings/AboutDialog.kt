package com.salarybook.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.salarybook.data.AppInfo

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "关于 SalaryBook",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "版本：v${AppInfo.VERSION_NAME}",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )

                AboutSectionTitle("功能介绍")
                AboutBody(
                    "SalaryBook 是一款个人工资与工时记账工具，所有数据仅保存在本机：\n" +
                            "• 薪资模式：支持月薪、底薪+加班费、时薪、日薪等工资方案；\n" +
                            "• 工资项目：内置项目可启用/停用，自定义收入与扣款项目可增删改查；\n" +
                            "• 记工时：记录每天工作时段，自动区分正常工时与工作日/休息日/节假日加班；\n" +
                            "• 日历：按天查看、编辑、删除和补记工时，支持手动标记休息日与缺勤日；\n" +
                            "• 工资报表：可自由选择任意月份、季度、年度，支持导出 Excel/Word/PDF/CSV；\n" +
                            "• 个人档案：记录姓名、岗位、公司，以及每月社保、公积金、年金、固定补贴/奖金等；\n" +
                            "• 工资条：按纸质工资明细单样式导出，可任选多个月份或整个季度/全年；\n" +
                            "• 数据备份与恢复：把全部档案、个人档案、工时记录、模板、休息日和缺勤标记导出为 JSON 备份。"
                )

                AboutSectionTitle("使用说明")
                AboutBody(
                    "1. 先在「我的 → 薪资模式」创建档案，按需配置工资项目；\n" +
                            "2. 在「我的 → 个人档案」填写个人信息和每月固定社保、公积金等项目；\n" +
                            "3. 每天在「记工时」或「日历」中记录工作时段，系统自动计算工资；\n" +
                            "4. 在「工资报表」选择月份/季度/年度查看汇总并导出；\n" +
                            "5. 在「我的 → 导出工资条」选择月份和格式导出工资明细单；\n" +
                            "6. 更换手机或卸载前，请先用「数据备份」保存 JSON 文件。"
                )

                AboutSectionTitle("数据与升级")
                AboutBody(
                    "覆盖安装新版本不会丢失原有数据。若系统提示无法安装，请确认新旧安装包使用同一签名；" +
                            "卸载会清除本机数据，请务必先备份。"
                )

                Spacer(Modifier.height(4.dp))

                AboutSectionTitle("联系作者")
                AboutBody("邮箱：${AppInfo.DEVELOPER_EMAIL}")

                AboutSectionTitle("支持作者（支付宝打赏）")
                AboutBody("支付宝账号：${AppInfo.ALIPAY_ACCOUNT}")

                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(AppInfo.ALIPAY_ACCOUNT))
                        copied = true
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (copied) "已复制支付宝账号" else "复制支付宝账号")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了")
            }
        }
    )
}

@Composable
private fun AboutSectionTitle(text: String) {
    Text(
        text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun AboutBody(text: String) {
    Text(
        text,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}