package com.salarybook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AbsentDayDao {

    @Query("SELECT * FROM absent_days ORDER BY workDate ASC")
    fun getAllAbsentDays(): Flow<List<AbsentDayEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(absentDay: AbsentDayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAbsentDays(absentDays: List<AbsentDayEntity>)

    @Query("DELETE FROM absent_days WHERE workDate = :date")
    suspend fun deleteByDate(date: String)

    @Query("DELETE FROM absent_days")
    suspend fun clearAbsentDays()
}