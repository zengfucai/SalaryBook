
package com.salarybook.data

import androidx.room.withTransaction
import com.salarybook.data.local.AbsentDayEntity
import com.salarybook.data.local.PersonalProfileEntity
import com.salarybook.data.local.RestDayEntity
import com.salarybook.data.local.SalaryDatabase
import com.salarybook.data.local.WorkProfileEntity
import com.salarybook.data.local.WorkRecordEntity
import kotlinx.coroutines.flow.Flow

class SalaryRepository(
    private val database: SalaryDatabase
) {

    private val profileDao = database.workProfileDao()
    private val recordDao = database.workRecordDao()
    private val personalProfileDao = database.personalProfileDao()
    private val restDayDao = database.restDayDao()
    private val absentDayDao = database.absentDayDao()

    // ---------------- 工作档案 ----------------

    fun getAllProfiles(): Flow<List<WorkProfileEntity>> {
        return profileDao.getAllProfiles()
    }

    fun getActiveProfile(): Flow<WorkProfileEntity?> {
        return profileDao.getActiveProfile()
    }

    suspend fun getProfileById(id: Long): WorkProfileEntity? {
        return profileDao.getProfileById(id)
    }

    suspend fun addProfile(profile: WorkProfileEntity): Long {
        val id = profileDao.insert(profile)

        if (profile.isActive) {
            profileDao.setActiveProfile(id)
        }

        return id
    }

    suspend fun updateProfile(profile: WorkProfileEntity) {
        profileDao.update(profile)

        if (profile.isActive) {
            profileDao.setActiveProfile(profile.id)
        }
    }

    // 删除档案不会删除工资记录
    suspend fun deleteProfile(profile: WorkProfileEntity) {
        profileDao.delete(profile)
    }

    suspend fun switchProfile(id: Long) {
        profileDao.setActiveProfile(id)
    }

    // ---------------- 每日工时记录 ----------------

    fun getAllRecords(): Flow<List<WorkRecordEntity>> {
        return recordDao.getAllRecords()
    }

    fun getRecordsByProfile(
        profileId: Long
    ): Flow<List<WorkRecordEntity>> {
        return recordDao.getRecordsByProfile(profileId)
    }

    suspend fun getRecordById(
        recordId: Long
    ): WorkRecordEntity? {
        return recordDao.getRecordById(recordId)
    }

    suspend fun getRecordsByDate(
        date: String
    ): List<WorkRecordEntity> {
        return recordDao.getRecordsByDate(date)
    }

    fun getRecordsByDateRange(
        profileId: Long,
        startDate: String,
        endDate: String
    ): Flow<List<WorkRecordEntity>> {
        return recordDao.getRecordsByDateRange(
            profileId,
            startDate,
            endDate
        )
    }

    fun getAllRecordsByDateRange(
        startDate: String,
        endDate: String
    ): Flow<List<WorkRecordEntity>> {
        return recordDao.getAllRecordsByDateRange(
            startDate,
            endDate
        )
    }

    suspend fun getRecordByDate(
        profileId: Long,
        date: String
    ): WorkRecordEntity? {
        return recordDao.getRecordByDate(profileId, date)
    }

    suspend fun getRecordByDate(
        date: String
    ): WorkRecordEntity? {
        return recordDao.getRecordByDateGlobal(date)
    }

    suspend fun saveRecord(record: WorkRecordEntity): Long {
        // 同一天全局只允许一条记录：已存在则更新原记录，避免重复累计工时
        val existing = recordDao.getRecordByDateGlobal(record.workDate)
        return if (existing != null) {
            recordDao.update(
                record.copy(
                    id = existing.id,
                    createdAt = existing.createdAt
                )
            )
            existing.id
        } else {
            recordDao.insert(record)
        }
    }

    suspend fun updateRecord(record: WorkRecordEntity) {
        val sameDate = recordDao.getRecordByDateGlobal(record.workDate)
        if (sameDate != null && sameDate.id != record.id) {
            // 编辑时改成另一个已有记录的日期：合并到目标日期并删除旧记录
            recordDao.update(
                record.copy(
                    id = sameDate.id,
                    createdAt = sameDate.createdAt
                )
            )
            recordDao.deleteById(record.id)
        } else {
            recordDao.update(record)
        }
    }

    suspend fun deleteRecord(record: WorkRecordEntity) {
        recordDao.delete(record)
    }

    // ---------------- 工资统计 ----------------

    fun getTotalPay(
        profileId: Long,
        startDate: String,
        endDate: String
    ): Flow<Double> {
        return recordDao.getTotalPay(
            profileId,
            startDate,
            endDate
        )
    }

    fun getWorkDayCount(
        profileId: Long,
        startDate: String,
        endDate: String
    ): Flow<Int> {
        return recordDao.getWorkDayCount(
            profileId,
            startDate,
            endDate
        )
    }
    // ---------------- 个人档案 ----------------

    fun getPersonalProfile(): Flow<PersonalProfileEntity?> {
        return personalProfileDao.getPersonalProfile()
    }

    suspend fun getPersonalProfileOnce(): PersonalProfileEntity? {
        return personalProfileDao.getPersonalProfileOnce()
    }

    suspend fun savePersonalProfile(profile: PersonalProfileEntity) {
        personalProfileDao.save(profile)
    }

    // ---------------- 手动休息日 ----------------

    fun getAllRestDays(): Flow<List<RestDayEntity>> {
        return restDayDao.getAllRestDays()
    }

    suspend fun setRestDay(date: String, marked: Boolean) {
        database.withTransaction {
            if (marked) {
                absentDayDao.deleteByDate(date)
                restDayDao.insert(RestDayEntity(workDate = date))
            } else {
                restDayDao.deleteByDate(date)
            }
        }
    }

    // ---------------- 手动缺勤日 ----------------

    fun getAllAbsentDays(): Flow<List<AbsentDayEntity>> {
        return absentDayDao.getAllAbsentDays()
    }

    suspend fun setAbsentDay(date: String, marked: Boolean) {
        database.withTransaction {
            if (marked) {
                restDayDao.deleteByDate(date)
                absentDayDao.insert(AbsentDayEntity(workDate = date))
            } else {
                absentDayDao.deleteByDate(date)
            }
        }
    }
}