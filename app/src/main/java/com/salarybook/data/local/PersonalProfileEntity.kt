package com.salarybook.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "personal_profiles")
data class PersonalProfileEntity(
    @PrimaryKey
    val id: Long = 1,

    val name: String = "",
    val jobTitle: String = "",
    val company: String = "",

    // 每月固定扣款项目
    val socialSecurity: Double = 0.0,
    val housingFund: Double = 0.0,
    val annuity: Double = 0.0,
    val otherDeduction: Double = 0.0,

    // 每月固定收入项目
    val fixedAllowance: Double = 0.0,
    val fixedBonus: Double = 0.0,

    // 自定义每月固定项目（JSON 数组：[{"name":"...","amount":100}]）
    val customIncomeJson: String = "[]",
    val customDeductionJson: String = "[]",

    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)