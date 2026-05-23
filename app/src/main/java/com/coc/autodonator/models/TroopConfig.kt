package com.coc.autodonator.models

import com.google.gson.annotations.SerializedName

data class TroopConfig(
    @SerializedName("name") val name: String,
    @SerializedName("minLevel") val minLevel: Int = 1,
    @SerializedName("maxSlots") val maxSlots: Int = 2,
    @SerializedName("enabled") val enabled: Boolean = true,
    @SerializedName("priority") val priority: Int = 0
)

data class CalibrationPoint(
    @SerializedName("x") val x: Int,
    @SerializedName("y") val y: Int
)

data class CalibrationData(
    @SerializedName("requestBubble") val requestBubble: CalibrationPoint? = null,
    @SerializedName("donateButton") val donateButton: CalibrationPoint? = null,
    @SerializedName("clanTab") val clanTab: CalibrationPoint? = null,
    @SerializedName("settingsGear") val settingsGear: CalibrationPoint? = null,
    @SerializedName("leaveClan") val leaveClan: CalibrationPoint? = null,
    @SerializedName("confirmLeave") val confirmLeave: CalibrationPoint? = null
)
