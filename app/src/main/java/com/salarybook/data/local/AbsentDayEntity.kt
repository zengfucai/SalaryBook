package com.salarybook.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "absent_days")
data class AbsentDayEntity(
    @PrimaryKey
    val workDate: String,
    val markedAt: Long = System.currentTimeMillis()
)