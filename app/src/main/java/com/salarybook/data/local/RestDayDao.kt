package com.salarybook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RestDayDao {

    @Query("SELECT * FROM rest_days ORDER BY workDate ASC")
    fun getAllRestDays(): Flow<List<RestDayEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(restDay: RestDayEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRestDays(restDays: List<RestDayEntity>)

    @Query("DELETE FROM rest_days WHERE workDate = :date")
    suspend fun deleteByDate(date: String)

    @Query("DELETE FROM rest_days")
    suspend fun clearRestDays()
}