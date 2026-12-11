package no.nav.dagpenger.datadeling.api

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodedPath
import no.nav.dagpenger.datadeling.Config
import no.nav.dagpenger.ktor.client.defaultHttpClient

class Tilgangsmaskin(
    val httpClient: HttpClient = defaultHttpClient,
) {
    suspend fun sjekkTilgang(
        bearerToken: String,
        ident: String,
    ): Boolean {
        val identForesporsel =
            IdentForesporsel(
                ident = ident,
                oppslagslogg = false,
                application = "dp-datadeling",
            )
        val obotoken = Config.obotokenStPeter(bearerToken)
        val response =
            httpClient.post {
                url {
                    host = "dp-stpeter.teamdagpenger"
                    encodedPath = "/api/v1/person"
                }
                header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                bearerAuth(obotoken)
                setBody(identForesporsel)
            }
        return response.status == HttpStatusCode.NoContent
    }
}

private data class IdentForesporsel(
    val ident: String,
    val oppslagslogg: Boolean,
    val application: String,
    val originRoute: String? = null,
)
