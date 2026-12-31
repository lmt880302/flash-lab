package com.lo.flashlab.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A saved editing project. [stateJson] is the opaque, UI/engine-owned
 * serialization of the edit state (filter, sliders, crop, ...); the data
 * layer stores it verbatim and never parses it. [sourceUri] is the string
 * form of the Photo Picker content URI for the original image.
 */
@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sourceUri: String,
    val stateJson: String,
    val thumbPath: String?,
    val updatedAt: Long
)

/** A named, reusable edit state (no source image attached). */
@Entity(tableName = "presets")
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val stateJson: String,
    val updatedAt: Long
)
