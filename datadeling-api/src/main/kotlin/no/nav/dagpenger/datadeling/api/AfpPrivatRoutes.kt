package no.nav.dagpenger.datadeling.api

import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import no.nav.dagpenger.behandling.PerioderService
import no.nav.dagpenger.datadeling.Config
import no.nav.dagpenger.datadeling.api.ressurs.RessursService
import no.nav.dagpenger.datadeling.models.DatadelingResponseAfpDTO
import no.nav.dagpenger.datadeling.models.PeriodeAfpDTO
import java.util.UUID

fun Route.afpPrivatRoutes(
    ressursService: RessursService,
    perioderService: PerioderService,
) {
    authenticate("afpPrivat") {
        route("/dagpenger/datadeling/v1/periode") {
            post {
                withContext(Dispatchers.IO) {
                    val request = call.receiveDatadelingRequest()
                    val ressurs = requireNotNull(ressursService.opprett(request))
                    val ressursUrl = "${Config.dpDatadelingUrl}/dagpenger/datadeling/v1/periode/${ressurs.uuid}"
                    launch {
                        try {
                            val perioder: DatadelingResponseAfpDTO =
                                perioderService.hentDagpengeperioderAvgrenset(request).let {
                                    DatadelingResponseAfpDTO(
                                        personIdent = it.personIdent,
                                        perioder =
                                            it.perioder.map { periode ->
                                                PeriodeAfpDTO(
                                                    fraOgMedDato = periode.fraOgMedDato,
                                                    tilOgMedDato = periode.tilOgMedDato,
                                                    ytelseType = periode.ytelseType,
                                                )
                                            },
                                    )
                                }
                            ressursService.ferdigstill(ressurs.uuid, perioder)
                        } catch (e: Exception) {
                            ressursService.markerSomFeilet(ressurs.uuid)
                        }
                    }

                    call.respond(HttpStatusCode.Created, ressursUrl)
                }
            }

            get("/{uuid}") {
                val ressursRef = UUID.fromString(call.parameters["uuid"])
                val ressurs = ressursService.hent(ressursRef)
                ressurs?.let { ressurs ->
                    call.respond(HttpStatusCode.OK, ressurs)
                } ?: call.respond(HttpStatusCode.NotFound)
            }
        }
    }
}
