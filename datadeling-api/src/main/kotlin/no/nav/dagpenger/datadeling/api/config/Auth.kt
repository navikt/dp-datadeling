package no.nav.dagpenger.datadeling.api.config

import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.principal

internal fun String.parseISO6523ToOrgnummer(): String {
    val strings = this.split(":")
    if (strings.size != 2) {
        throw IllegalArgumentException("Feil format på ISO6523-formatted string: $this")
    }
    val muligOrgnummer = strings.last()

    if (muligOrgnummer.length != 9) {
        throw IllegalArgumentException("Feil lengde på orgnummer. Forventet 9 siffer men var: $muligOrgnummer")
    }

    if (!muligOrgnummer.all { it.isDigit() }) {
        throw IllegalArgumentException("Orgnummer må bestå av kun siffer men var: $muligOrgnummer")
    }

    return muligOrgnummer
}

fun ApplicationCall.konsument(): String = principal<EntraIdPrinsipal>()?.navn ?: principal<MaskinportenPrinsipal>()?.orgnummer ?: "ukjent"

class MaskinportenPrinsipal(
    val jwt: JWTPrincipal,
) {
    val orgnummer =
        jwt
            .payload
            .claims
            .getValue("consumer")
            .asMap()
            .getValue("ID")
            .toString()
            .parseISO6523ToOrgnummer()
            .let { "orgnr-$it" }
}

sealed class EntraIdPrinsipal(
    val jwt: JWTPrincipal,
) {
    val applicationId = requireNotNull(jwt.getClaim("azp", String::class))

    abstract val navn: String

    class AppPrinsipal(
        jwt: JWTPrincipal,
    ) : EntraIdPrinsipal(jwt) {
        override val navn = requireNotNull(jwt.getClaim("azp_name", String::class))
        val roller = jwt.getListClaim("roles", String::class).toSet()
    }

    class AnsattPrinsipal(
        jwt: JWTPrincipal,
        val bearerToken: String,
    ) : EntraIdPrinsipal(jwt) {
        override val navn = requireNotNull(jwt.getClaim("NAVident", String::class))
    }
}
