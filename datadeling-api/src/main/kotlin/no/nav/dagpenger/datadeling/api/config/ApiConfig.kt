package no.nav.dagpenger.datadeling.api.config

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import no.nav.dagpenger.datadeling.AppConfig

fun Application.authentication(appConfig: AppConfig) {
    install(Authentication) {
        with(appConfig.maskinporten) {
            jwt("afpPrivat") {
                verifier(jwkProvider, issuer) {
                    withClaim("scope", scope)
                }
                validate { cred ->
                    MaskinportenPrinsipal(JWTPrincipal(cred.payload))
                }
            }
        }

        with(appConfig.azure) {
            jwt("azure") {
                verifier(jwkProvider, issuer) {
                    withAudience(scope)
                    withClaimPresence("azp")
                    withClaimPresence("idtyp")
                }
                validate { cred ->
                    val jwt = JWTPrincipal(cred.payload)
                    when (cred.getClaim("idtyp", String::class)) {
                        "app" -> EntraIdPrinsipal.AppPrinsipal(jwt)
                        else -> EntraIdPrinsipal.AnsattPrinsipal(jwt)
                    }
                }
            }
        }
    }
}
