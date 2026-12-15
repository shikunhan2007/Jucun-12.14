
package com.jucun.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfile(
    @PrimaryKey
    val id: Int = 1,

    val identities: String,
    val majors: String,
    val occupations: String,
    val lifeAreas: String,

    val updatedAt: Long
)
