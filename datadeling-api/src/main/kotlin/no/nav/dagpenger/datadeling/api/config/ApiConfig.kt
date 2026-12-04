package no.nav.dagpenger.datadeling.api.config

import io.ktor.http.auth.HttpAuthHeader
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.auth.parseAuthorizationHeader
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
                }
                validate { cred ->
                    val jwt = JWTPrincipal(cred.payload)
                    when (cred.getClaim("idtyp", String::class)) {
                        "app" -> EntraIdPrinsipal.AppPrinsipal(jwt)
                        else -> EntraIdPrinsipal.AnsattPrinsipal(jwt, requireNotNull(bearerToken))
                    }
                }
            }
        }
    }
}

private val ApplicationCall.bearerToken: String? get() {
    val httpAuthHeader = request.parseAuthorizationHeader() ?: return null
    if (httpAuthHeader !is HttpAuthHeader.Single) return null
    return httpAuthHeader.blob
}
