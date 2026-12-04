package no.nav.dagpenger.datadeling.api

import io.ktor.http.ContentType
import io.ktor.serialization.jackson3.JacksonConverter
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.swagger.swaggerUI
import io.ktor.server.routing.routing
import no.nav.dagpenger.behandling.BeregningerService
import no.nav.dagpenger.behandling.DagpengestatusService
import no.nav.dagpenger.behandling.PerioderService
import no.nav.dagpenger.datadeling.AppConfig
import no.nav.dagpenger.datadeling.Config
import no.nav.dagpenger.datadeling.api.config.authentication
import no.nav.dagpenger.datadeling.api.plugins.configureConsumerContext
import no.nav.dagpenger.datadeling.api.plugins.configureMetrics
import no.nav.dagpenger.datadeling.api.plugins.configureStatusPages
import no.nav.dagpenger.datadeling.api.ressurs.RessursService
import no.nav.dagpenger.datadeling.objectMapper
import no.nav.dagpenger.meldekort.MeldekortService

fun Application.datadelingApi(
    config: AppConfig = Config.appConfig,
    perioderService: PerioderService,
    meldekortService: MeldekortService,
    beregningerService: BeregningerService,
    dagpengestatusService: DagpengestatusService,
    ressursService: RessursService,
    sakService: SakService,
    tilgangsmaskin: Tilgangsmaskin,
) {
    // ContentNegotiation var tidligere satt opp av naisApp(); må installeres her nå som
    // vi kjører på ktor-appen RapidApplication setter opp selv.
    install(ContentNegotiation) {
        register(ContentType.Application.Json, JacksonConverter(objectMapper))
    }
    configureStatusPages()
    authentication(config)
    configureConsumerContext()
    configureMetrics()

    routing {
        swaggerUI(path = "openapi", swaggerFile = "datadeling-api.yaml")
        afpPrivatRoutes(ressursService, perioderService)
        dagpengerRoutes(perioderService, meldekortService, dagpengestatusService, tilgangsmaskin)
        beregningerRoutes(beregningerService, tilgangsmaskin)
        sakRoutes(sakService, tilgangsmaskin)
    }
}
