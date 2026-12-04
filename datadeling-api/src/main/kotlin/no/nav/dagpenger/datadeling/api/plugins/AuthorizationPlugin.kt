package no.nav.dagpenger.datadeling.api.plugins

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.createRouteScopedPlugin
import io.ktor.server.auth.AuthenticationChecked
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal
import io.ktor.server.response.respond
import no.nav.dagpenger.datadeling.api.config.EntraIdPrinsipal

private val sikkerlogger = KotlinLogging.logger("tjenestekall")
private val logger = KotlinLogging.logger {}

data class EntraIdKonsument(
    val konsumentnavn: String,
    val roller: Set<String>,
)

val ApplicationCall.entraIdKonsument get() =
    principal<JWTPrincipal>()?.let {
        when {
            it.getClaim("idtyp", String::class) == "app" -> {
                EntraIdKonsument(
                    konsumentnavn = requireNotNull(it.getClaim("azp_name", String::class)),
                    roller = it.getListClaim("roles", String::class).toSet(),
                )
            }

            else -> {
                EntraIdKonsument(
                    konsumentnavn = requireNotNull(it.getClaim("NAVident", String::class)),
                    roller = it.getListClaim("groups", String::class).toSet(),
                )
            }
        }
    }

val AuthorizationPlugin =
    createRouteScopedPlugin(
        name = "AuthorizationPlugin",
        createConfiguration = ::PluginConfiguration,
    ) {
        val tilganger = pluginConfig.tilganger
        pluginConfig.apply {
            on(AuthenticationChecked) { call ->
                val appPrinsipal = call.principal<EntraIdPrinsipal.AppPrinsipal>() ?: return@on

                // azure-token-generator har ikke roller, men skal ha tilgang til alt for testing
                // todo: Bør styres av konfigurasjon i fremtiden?
                if (appPrinsipal.navn == "dev-gcp:nais:azure-token-generator") {
                    return@on
                }

                val roller: Set<String> = appPrinsipal.roller
                if (roller.none { it in tilganger }) {
                    sikkerlogger.warn {
                        "${appPrinsipal.navn} (${appPrinsipal.applicationId}) mangler tilgang til ${tilganger.joinToString(
                            ", " ,
                            "'",
                            "'",
                        )}"
                    }
                    logger.warn {
                        "Avslår kall fra ${appPrinsipal.navn} uten nødvendig tilgang (se sikkerlogg for detaljer)"
                    }
                    call.respond(HttpStatusCode.Forbidden)
                }
            }
        }
    }

class PluginConfiguration {
    var tilganger: Set<String> = emptySet()
}
