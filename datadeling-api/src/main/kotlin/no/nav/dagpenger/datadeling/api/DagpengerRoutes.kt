package no.nav.dagpenger.datadeling.api

import com.fasterxml.jackson.annotation.JsonInclude.Include.ALWAYS
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingContext
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import no.nav.dagpenger.behandling.DagpengestatusService
import no.nav.dagpenger.behandling.PerioderService
import no.nav.dagpenger.datadeling.api.config.EntraIdPrinsipal
import no.nav.dagpenger.datadeling.api.config.Tilgangsrolle
import no.nav.dagpenger.datadeling.api.plugins.kreverTilgang
import no.nav.dagpenger.datadeling.defaultLogger
import no.nav.dagpenger.datadeling.models.DagpengestatusRequestDTO
import no.nav.dagpenger.datadeling.models.DatadelingRequestDTO
import no.nav.dagpenger.datadeling.objectMapper
import no.nav.dagpenger.meldekort.MeldekortService

suspend fun RoutingContext.håndhevAnsattilgang(
    tilgangsmaskin: Tilgangsmaskin,
    ident: String,
): Boolean {
    val ansatt = call.principal<EntraIdPrinsipal.AnsattPrinsipal>() ?: return true
    if (tilgangsmaskin.sjekkTilgang(ansatt.bearerToken, ident)) return true

    call.respond(HttpStatusCode.Forbidden)
    return false
}

/**
 * Routes for datadeling av dagpenger-data til interne NAV-systemer.
 * Autentisering via Azure AD.
 */
fun Route.dagpengerRoutes(
    perioderService: PerioderService,
    meldekortService: MeldekortService,
    dagpengestatusService: DagpengestatusService,
    tilgangsmaskin: Tilgangsmaskin,
) {
    authenticate("azure") {
        route("/dagpenger/datadeling/v1") {
            perioderRoute(perioderService, tilgangsmaskin)
            meldekortRoute(meldekortService, tilgangsmaskin)
            dagpengestatusRoute(dagpengestatusService, tilgangsmaskin)
        }
    }
}

private fun Route.perioderRoute(
    perioderService: PerioderService,
    tilgangsmaskin: Tilgangsmaskin,
) {
    route("/perioder") {
        kreverTilgang(Tilgangsrolle.rettighetsperioder)
        post {
            val request = call.receive<DatadelingRequestDTO>()
            if (!håndhevAnsattilgang(tilgangsmaskin, request.personIdent)) return@post
            val response = perioderService.hentDagpengeperioder(request)

            call.respond(HttpStatusCode.OK, response)
        }
    }
}

private fun Route.meldekortRoute(
    meldekortService: MeldekortService,
    tilgangsmaskin: Tilgangsmaskin,
) {
    route("/meldekort") {
        kreverTilgang(Tilgangsrolle.meldekort)
        post {
            val request = call.receive<DatadelingRequestDTO>()
            if (!håndhevAnsattilgang(tilgangsmaskin, request.personIdent)) return@post
            try {
                val response = meldekortService.hentMeldekort(request)

                call.respond(HttpStatusCode.OK, response)
            } catch (e: Exception) {
                defaultLogger.error(e) { "Feil ved henting av meldekort" }
                throw e
            }
        }
    }
}

private val dagpengestatusObjectMapper =
    objectMapper
        .rebuild()
        .changeDefaultPropertyInclusion { incl ->
            incl.withContentInclusion(ALWAYS)
            incl.withValueInclusion(ALWAYS)
        }.build()

private fun Route.dagpengestatusRoute(
    dagpengestatusService: DagpengestatusService,
    tilgangsmaskin: Tilgangsmaskin,
) {
    route("/dagpengestatus") {
        kreverTilgang(Tilgangsrolle.dagpengestatus)
        post {
            val request = call.receive<DagpengestatusRequestDTO>()
            if (!håndhevAnsattilgang(tilgangsmaskin, request.personIdent)) return@post
            val response = dagpengestatusService.hentDagpengestatus(request)
            call.respondText(dagpengestatusObjectMapper.writeValueAsString(response), ContentType.Application.Json)
        }
    }
}
