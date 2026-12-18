package com.salarybook.data

import android.content.Context
import androidx.room.withTransaction
import com.salarybook.data.local.AbsentDayEntity
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.RestDayEntity
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 数据备份与恢复。
 *
 * 备份内容：
 * 1. 所有工资档案
 * 2. 所有工时记录（包括已删除档案对应的历史记录）
 * 3. 工作时段模板（SharedPreferences）
 */
class BackupManager(
    private val context: Context,
    private val database: SalaryDatabase
) {

    private val profileDao = database.workProfileDao()
    private val recordDao = database.workRecordDao()
    private val personalProfileDao = database.personalProfileDao()
    private val restDayDao = database.restDayDao()
    private val absentDayDao = database.absentDayDao()

    suspend fun exportToJson(): String = withContext(Dispatchers.IO) {
        val profiles = profileDao.getAllProfiles().first()
        val records = recordDao.getAllRecords().first()
        val personalProfile = personalProfileDao.getPersonalProfileOnce()
        val restDays = restDayDao.getAllRestDays().first()
        val absentDays = absentDayDao.getAllAbsentDays().first()

        val templates = JSONObject()
        context.getSharedPreferences(TEMPLATE_PREFS, Context.MODE_PRIVATE)
            .all
            .forEach { (key, value) ->
                if (key.startsWith(TEMPLATE_KEY_PREFIX) && value is String) {
                    templates.put(key, value)
                }
            }

        val root = JSONObject().apply {
            put("app", BACKUP_APP_NAME)
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())
            put(
                "profiles",
                JSONArray().also { array ->
                    profiles.forEach { array.put(profileToJson(it)) }
                }
            )
            put(
                "records",
                JSONArray().also { array ->
                    records.forEach { array.put(recordToJson(it)) }
                }
            )
            put("templates", templates)
            put(
                "restDays",
                JSONArray().also { array ->
                    restDays.forEach { day ->
                        array.put(JSONObject().apply {
                            put("workDate", day.workDate)
                            put("markedAt", day.markedAt)
                        })
                    }
                }
            )
            put(
                "absentDays",
                JSONArray().also { array ->
                    absentDays.forEach { day ->
                        array.put(JSONObject().apply {
                            put("workDate", day.workDate)
                            put("markedAt", day.markedAt)
                        })
                    }
                }
            )
            if (personalProfile != null) {
                put("personalProfile", personalProfileToJson(personalProfile))
            }
        }

        root.toString(2)
    }

    suspend fun importFromJson(json: String) = withContext(Dispatchers.IO) {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            throw IllegalArgumentException("备份文件格式不正确")
        }

        require(root.optString("app") == BACKUP_APP_NAME) {
            "这不是 SalaryBook 的备份文件"
        }

        val schemaVersion = root.optInt("schemaVersion", 0)
        require(schemaVersion == BACKUP_SCHEMA_VERSION) {
            "不支持的备份版本：$schemaVersion"
        }

        val profilesArray = root.optJSONArray("profiles") ?: JSONArray()
        val recordsArray = root.optJSONArray("records") ?: JSONArray()

        val profiles = buildList {
            for (i in 0 until profilesArray.length()) {
                val item = profilesArray.optJSONObject(i) ?: continue
                add(profileFromJson(item))
            }
        }

        val records = buildList {
            for (i in 0 until recordsArray.length()) {
                val item = recordsArray.optJSONObject(i) ?: continue
                add(recordFromJson(item))
            }
        }.sortedBy { it.id }.distinctBy { it.workDate }

        require(profiles.isNotEmpty() || records.isNotEmpty()) {
            "备份文件中没有可恢复的数据"
        }

        val personalProfile = root.optJSONObject("personalProfile")?.let {
            personalProfileFromJson(it)
        }
        val restDays = buildList {
            val array = root.optJSONArray("restDays") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val date = item.optString("workDate", "")
                if (date.isNotBlank()) {
                    add(
                        RestDayEntity(
                            workDate = date,
                            markedAt = item.optLong("markedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.distinctBy { it.workDate }
        val absentDays = buildList {
            val array = root.optJSONArray("absentDays") ?: JSONArray()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val date = item.optString("workDate", "")
                if (date.isNotBlank() && restDays.none { it.workDate == date }) {
                    add(
                        AbsentDayEntity(
                            workDate = date,
                            markedAt = item.optLong("markedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.distinctBy { it.workDate }

        database.withTransaction {
            recordDao.clearRecords()
            profileDao.clearProfiles()
            personalProfileDao.clearPersonalProfile()
            restDayDao.clearRestDays()
            absentDayDao.clearAbsentDays()

            if (profiles.isNotEmpty()) {
                profileDao.insertProfiles(profiles)
            }

            if (records.isNotEmpty()) {
                recordDao.insertRecords(records)
            }

            if (restDays.isNotEmpty()) {
                restDayDao.insertRestDays(restDays)
            }

            if (absentDays.isNotEmpty()) {
                absentDayDao.insertAbsentDays(absentDays)
            }

            if (personalProfile != null) {
                personalProfileDao.save(personalProfile)
            }
        }

        // 保证有且仅有一个当前档案
        val activeProfile = profiles.firstOrNull { it.isActive } ?: profiles.firstOrNull()
        if (activeProfile != null) {
            profileDao.setActiveProfile(activeProfile.id)
        }

        // 恢复工作时段模板
        val templates = root.optJSONObject("templates")
        val prefs = context.getSharedPreferences(TEMPLATE_PREFS, Context.MODE_PRIVATE)
        val editor = prefs.edit()

        prefs.all.keys
            .filter { it.startsWith(TEMPLATE_KEY_PREFIX) }
            .forEach { editor.remove(it) }

        templates?.keys()?.forEach { key ->
            if (key.startsWith(TEMPLATE_KEY_PREFIX)) {
                editor.putString(key, templates.optString(key))
            }
        }

        editor.apply()
    }

    private fun profileToJson(profile: WorkProfileEntity): JSONObject {
        return JSONObject().apply {
            put("id", profile.id)
            put("name", profile.name)
            put("salaryType", profile.salaryType)
            put("monthlySalary", profile.monthlySalary)
            put("hourlyRate", profile.hourlyRate)
            put("dailyRate", profile.dailyRate)
            put("weeklyRate", profile.weeklyRate)
            put("pieceRate", profile.pieceRate)
            put("commissionRate", profile.commissionRate)
            put("monthlyAllocationDays", profile.monthlyAllocationDays)
            put("weeklyAllocationDays", profile.weeklyAllocationDays)
            put("standardHoursPerDay", profile.standardHoursPerDay)
            put("weekdayOvertimeMultiplier", profile.weekdayOvertimeMultiplier)
            put("restDayOvertimeMultiplier", profile.restDayOvertimeMultiplier)
            put("holidayOvertimeMultiplier", profile.holidayOvertimeMultiplier)
            put("nightAllowancePerHour", profile.nightAllowancePerHour)
            put("customIncomeNames", profile.customIncomeNames)
            put("customDeductionNames", profile.customDeductionNames)
            put("enabledSalaryItems", profile.enabledSalaryItems)
            put("isActive", profile.isActive)
            put("createdAt", profile.createdAt)
        }
    }

    private fun profileFromJson(item: JSONObject): WorkProfileEntity {
        return WorkProfileEntity(
            id = item.optLong("id", 0L),
            name = item.optString("name", "未命名档案"),
            salaryType = item.optString("salaryType", "HOURLY"),
            monthlySalary = item.optDouble("monthlySalary", 0.0),
            hourlyRate = item.optDouble("hourlyRate", 0.0),
            dailyRate = item.optDouble("dailyRate", 0.0),
            weeklyRate = item.optDouble("weeklyRate", 0.0),
            pieceRate = item.optDouble("pieceRate", 0.0),
            commissionRate = item.optDouble("commissionRate", 0.0),
            monthlyAllocationDays = item.optDouble("monthlyAllocationDays", 0.0),
            weeklyAllocationDays = item.optDouble("weeklyAllocationDays", 0.0),
            standardHoursPerDay = item.optDouble("standardHoursPerDay", 8.0),
            weekdayOvertimeMultiplier = item.optDouble("weekdayOvertimeMultiplier", 1.5),
            restDayOvertimeMultiplier = item.optDouble("restDayOvertimeMultiplier", 2.0),
            holidayOvertimeMultiplier = item.optDouble("holidayOvertimeMultiplier", 3.0),
            nightAllowancePerHour = item.optDouble("nightAllowancePerHour", 0.0),
            customIncomeNames = item.optString("customIncomeNames", ""),
            customDeductionNames = item.optString("customDeductionNames", ""),
            enabledSalaryItems = item.optString("enabledSalaryItems", ""),
            isActive = item.optBoolean("isActive", false),
            createdAt = item.optLong("createdAt", System.currentTimeMillis())
        )
    }

    private fun recordToJson(record: WorkRecordEntity): JSONObject {
        return JSONObject().apply {
            put("id", record.id)
            put("profileId", record.profileId)
            put("workDate", record.workDate)
            putNullable("startTimeMillis", record.startTimeMillis)
            putNullable("endTimeMillis", record.endTimeMillis)
            put("breakMinutes", record.breakMinutes)
            put("normalMinutes", record.normalMinutes)
            put("overtimeMinutes", record.overtimeMinutes)
            put("overtimeType", record.overtimeType)
            put("workSegmentsJson", record.workSegmentsJson)
            put("pieceCount", record.pieceCount)
            put("piecePay", record.piecePay)
            put("commissionBase", record.commissionBase)
            put("commissionPay", record.commissionPay)
            put("bonus", record.bonus)
            put("allowance", record.allowance)
            put("nightAllowance", record.nightAllowance)
            put("nightHours", record.nightHours)
            put("deduction", record.deduction)
            put("paidUnits", record.paidUnits)
            put("customIncomeValues", record.customIncomeValues)
            put("customDeductionValues", record.customDeductionValues)
            put("notes", record.notes)
            put("snapshotHourlyRate", record.snapshotHourlyRate)
            put("snapshotOvertimeMultiplier", record.snapshotOvertimeMultiplier)
            put("snapshotPieceRate", record.snapshotPieceRate)
            put("salaryRuleSnapshot", record.salaryRuleSnapshot)
            put("calculationDetails", record.calculationDetails)
            put("normalPay", record.normalPay)
            put("overtimePay", record.overtimePay)
            put("totalPay", record.totalPay)
            putNullable("receivedPay", record.receivedPay)
            putNullable("receivedAt", record.receivedAt)
            put("createdAt", record.createdAt)
            put("updatedAt", record.updatedAt)
            put("profileNameSnapshot", record.profileNameSnapshot)
        }
    }

    private fun recordFromJson(item: JSONObject): WorkRecordEntity {
        return WorkRecordEntity(
            id = item.optLong("id", 0L),
            profileId = item.optLong("profileId", 1L),
            workDate = item.optString("workDate", ""),
            startTimeMillis = item.optNullableLong("startTimeMillis"),
            endTimeMillis = item.optNullableLong("endTimeMillis"),
            breakMinutes = item.optInt("breakMinutes", 0),
            normalMinutes = item.optInt("normalMinutes", 0),
            overtimeMinutes = item.optInt("overtimeMinutes", 0),
            overtimeType = item.optString("overtimeType", "NONE"),
            workSegmentsJson = item.optString("workSegmentsJson", "[]"),
            pieceCount = item.optDouble("pieceCount", 0.0),
            piecePay = item.optDouble("piecePay", 0.0),
            commissionBase = item.optDouble("commissionBase", 0.0),
            commissionPay = item.optDouble("commissionPay", 0.0),
            bonus = item.optDouble("bonus", 0.0),
            allowance = item.optDouble("allowance", 0.0),
            nightAllowance = item.optDouble("nightAllowance", 0.0),
            nightHours = item.optDouble("nightHours", 0.0),
            deduction = item.optDouble("deduction", 0.0),
            paidUnits = item.optDouble("paidUnits", 1.0),
            customIncomeValues = item.optString("customIncomeValues", ""),
            customDeductionValues = item.optString("customDeductionValues", ""),
            notes = item.optString("notes", ""),
            snapshotHourlyRate = item.optDouble("snapshotHourlyRate", 0.0),
            snapshotOvertimeMultiplier = item.optDouble("snapshotOvertimeMultiplier", 1.0),
            snapshotPieceRate = item.optDouble("snapshotPieceRate", 0.0),
            salaryRuleSnapshot = item.optString("salaryRuleSnapshot", ""),
            calculationDetails = item.optString("calculationDetails", ""),
            normalPay = item.optDouble("normalPay", 0.0),
            overtimePay = item.optDouble("overtimePay", 0.0),
            totalPay = item.optDouble("totalPay", 0.0),
            receivedPay = item.optNullableDouble("receivedPay"),
            receivedAt = item.optNullableLong("receivedAt"),
            createdAt = item.optLong("createdAt", System.currentTimeMillis()),
            updatedAt = item.optLong("updatedAt", System.currentTimeMillis()),
            profileNameSnapshot = item.optString("profileNameSnapshot", "")
        )
    }

    private fun personalProfileToJson(profile: PersonalProfileEntity): JSONObject {
        return JSONObject().apply {
            put("id", profile.id)
            put("name", profile.name)
            put("jobTitle", profile.jobTitle)
            put("company", profile.company)
            put("socialSecurity", profile.socialSecurity)
            put("housingFund", profile.housingFund)
            put("annuity", profile.annuity)
            put("otherDeduction", profile.otherDeduction)
            put("fixedAllowance", profile.fixedAllowance)
            put("fixedBonus", profile.fixedBonus)
            put("customIncomeJson", profile.customIncomeJson)
            put("customDeductionJson", profile.customDeductionJson)
            put("notes", profile.notes)
            put("updatedAt", profile.updatedAt)
        }
    }

    private fun personalProfileFromJson(item: JSONObject): PersonalProfileEntity {
        return PersonalProfileEntity(
            id = 1L,
            name = item.optString("name", ""),
            jobTitle = item.optString("jobTitle", ""),
            company = item.optString("company", ""),
            socialSecurity = item.optDouble("socialSecurity", 0.0),
            housingFund = item.optDouble("housingFund", 0.0),
            annuity = item.optDouble("annuity", 0.0),
            otherDeduction = item.optDouble("otherDeduction", 0.0),
            fixedAllowance = item.optDouble("fixedAllowance", 0.0),
            fixedBonus = item.optDouble("fixedBonus", 0.0),
            customIncomeJson = item.optString("customIncomeJson", "[]"),
            customDeductionJson = item.optString("customDeductionJson", "[]"),
            notes = item.optString("notes", ""),
            updatedAt = item.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    private fun JSONObject.putNullable(key: String, value: Long?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.putNullable(key: String, value: Double?) {
        if (value == null) put(key, JSONObject.NULL) else put(key, value)
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }

    private fun JSONObject.optNullableDouble(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        return optDouble(key)
    }

    companion object {
        const val TEMPLATE_PREFS = "work_segment_templates"
        const val TEMPLATE_KEY_PREFIX = "profile_"
        private const val BACKUP_APP_NAME = "SalaryBook"
        private const val BACKUP_SCHEMA_VERSION = 1
    }
}