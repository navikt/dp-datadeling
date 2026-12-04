package no.nav.dagpenger.datadeling.api

import io.ktor.client.request.request
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import no.nav.dagpenger.datadeling.api.config.Tilgangsrolle
import no.nav.dagpenger.datadeling.api.plugins.kreverTilgang
import no.nav.dagpenger.datadeling.models.DatadelingRequestDTO
import no.nav.dagpenger.datadeling.models.SakInkluderDTO
import java.time.LocalDate
import java.util.UUID

/**
 * Routes for saker: med status utledet fra behandlingene i dp-sak.
 * Autentisering via Azure AD.
 */
fun Route.sakRoutes(
    sakService: SakService,
    tilgangsmaskin: Tilgangsmaskin,
) {
    authenticate("azure") {
        route("/dagpenger/datadeling/v1/saker") {
            kreverTilgang(Tilgangsrolle.saker)
            post {
                val inkluder = call.valgteInkluder() ?: return@post call.respond(HttpStatusCode.BadRequest)
                val dato = call.valgtDato() ?: return@post call.respond(HttpStatusCode.BadRequest)
                val request = call.receive<DatadelingRequestDTO>()
                if (!håndhevAnsattilgang(tilgangsmaskin, request.personIdent)) return@post
                call.respond(HttpStatusCode.OK, sakService.hentSaker(request, inkluder, dato.verdi))
            }
            get("/{sakId}") {
                val inkluder = call.valgteInkluder() ?: return@get call.respond(HttpStatusCode.BadRequest)
                val dato = call.valgtDato() ?: return@get call.respond(HttpStatusCode.BadRequest)
                val sakId = call.sakId() ?: return@get call.respond(HttpStatusCode.BadRequest)
                val (sak, personIdent) =
                    sakService.hentSak(sakId, inkluder, dato.verdi) ?: return@get call.respond(HttpStatusCode.NotFound)
                if (!håndhevAnsattilgang(tilgangsmaskin, personIdent)) return@get
                call.respond(HttpStatusCode.OK, sak)
            }
        }
    }
}

private fun RoutingCall.sakId(): UUID? = runCatching { UUID.fromString(parameters["sakId"]) }.getOrNull()

private class ValgtDato(
    val verdi: LocalDate?,
)

// Returnerer null hvis gjelderFor ikke er en gyldig dato (yyyy-MM-dd)
private fun RoutingCall.valgtDato(): ValgtDato? {
    val dato = request.queryParameters["gjelderFor"] ?: return ValgtDato(null)
    return runCatching { LocalDate.parse(dato) }.getOrNull()?.let { ValgtDato(it) }
}

// Returnerer null hvis include inneholder ukjente verdier
private fun RoutingCall.valgteInkluder(): Set<SakInkluderDTO>? {
    val verdier =
        request.queryParameters["include"]
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() } ?: return emptySet()
    val inkluder = verdier.map { SakInkluderDTO.fromValue(it) }
    return if (inkluder.any { it == null }) null else inkluder.filterNotNull().toSet()
}
