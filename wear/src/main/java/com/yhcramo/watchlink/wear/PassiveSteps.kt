package com.yhcramo.watchlink.wear

import android.content.Context
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.getCapabilities

/** Daily totals we would like to collect (each one is only requested if supported). */
internal val DAILY_TYPES: List<DataType<*, *>> = listOf(
    DataType.STEPS_DAILY,
    DataType.DISTANCE_DAILY,
    DataType.CALORIES_DAILY,
    DataType.FLOORS_DAILY,
)

/** Passive data types this device exposes for background collection. */
internal suspend fun supportedPassiveTypes(context: Context): Set<DataType<*, *>> =
    runCatching {
        HealthServices.getClient(context)
            .passiveMonitoringClient
            .getCapabilities()
            .supportedDataTypesPassiveMonitoring
    }.getOrDefault(emptySet())

/** The subset of [DAILY_TYPES] the watch actually supports. */
internal suspend fun supportedDailyTypes(context: Context): Set<DataType<*, *>> =
    supportedPassiveTypes(context).filterTo(LinkedHashSet()) { it in DAILY_TYPES }

internal fun dailyPassiveConfig(types: Set<DataType<*, *>>): PassiveListenerConfig =
    PassiveListenerConfig.builder()
        .setDataTypes(types)
        .build()

internal fun stepsPassiveConfig(): PassiveListenerConfig =
    PassiveListenerConfig.builder()
        .setDataTypes(setOf(DataType.STEPS_DAILY))
        .build()

/**
 * Asks Health Services to deliver daily-total batches to [WearPassiveListenerService]
 * even when no part of the app is running.
 *
 * Registrations do not survive a reboot, which is why [BootReceiver] calls this
 * again through [RestorePassiveMonitoringWorker].
 */
internal suspend fun registerPassiveMonitoring(context: Context): Boolean {
    val types = supportedDailyTypes(context)
    if (types.isEmpty()) return false
    return runCatching {
        HealthServices.getClient(context)
            .passiveMonitoringClient
            .setPassiveListenerServiceAsync(
                WearPassiveListenerService::class.java,
                dailyPassiveConfig(types),
            )
    }.isSuccess
}
