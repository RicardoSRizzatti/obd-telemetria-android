package io.github.ricardosrizzatti.obdtelemetria.di

import android.content.Context
import android.os.Build
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.ricardosrizzatti.obdtelemetria.BuildConfig
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.battery.BatteryController
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.AndroidTransportFactory
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabEnvironment
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.TransportFactory
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports.Exporter
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports.ReportStore
import io.github.ricardosrizzatti.obdtelemetria.transport.android.BleScanner
import io.github.ricardosrizzatti.obdtelemetria.transport.android.ClassicScanner
import java.io.File
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import javax.inject.Singleton

/** Grafo do Comm Lab: o núcleo usa injeção por construtor; o Hilt só monta as peças no :app (ADR 0001). */
@Module
@InstallIn(SingletonComponent::class)
object CommLabModule {
    @Provides
    @Singleton
    fun environment(
        @ApplicationContext context: Context,
    ): CommLabEnvironment =
        CommLabEnvironment(
            baseDir = File(context.filesDir, "commlab"),
            exportDir = File(context.cacheDir, "export"),
            appVersion = BuildConfig.VERSION_NAME,
            appBuild = BuildConfig.VERSION_CODE,
            phone = PhoneSection(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
            now = { OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString() },
        )

    @Provides
    @Singleton
    fun transportFactory(
        @ApplicationContext context: Context,
    ): TransportFactory = AndroidTransportFactory(context)

    @Provides
    @Singleton
    fun connection(
        environment: CommLabEnvironment,
        factory: TransportFactory,
    ): CommLabConnection = CommLabConnection(environment, factory)

    @Provides
    @Singleton
    fun battery(connection: CommLabConnection): BatteryController = BatteryController(connection)

    @Provides
    @Singleton
    fun reports(environment: CommLabEnvironment): ReportStore = ReportStore(environment)

    @Provides
    @Singleton
    fun exporter(
        @ApplicationContext context: Context,
        environment: CommLabEnvironment,
    ): Exporter = Exporter(context, environment)

    @Provides
    @Singleton
    fun bleScanner(): BleScanner = BleScanner()

    @Provides
    @Singleton
    fun classicScanner(
        @ApplicationContext context: Context,
    ): ClassicScanner = ClassicScanner(context)
}
