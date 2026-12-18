package com.salarybook.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonalProfileDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(profile: PersonalProfileEntity)

    @Query("SELECT * FROM personal_profiles WHERE id = 1 LIMIT 1")
    fun getPersonalProfile(): Flow<PersonalProfileEntity?>

    @Query("SELECT * FROM personal_profiles WHERE id = 1 LIMIT 1")
    suspend fun getPersonalProfileOnce(): PersonalProfileEntity?

    @Query("DELETE FROM personal_profiles")
    suspend fun clearPersonalProfile()
}