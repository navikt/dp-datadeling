package no.nav.dagpenger.datadeling.api

import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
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
        val obotoken = Config.obotokenTilgangsmaskin(bearerToken)
        val response =
            httpClient.post {
                url {
                    host = "populasjonstilgangskontroll.tilgangsmaskin"
                    encodedPath = "/api/v1/kjerne"
                }
                bearerAuth(obotoken)
                header("API-versjon", "2")
                setBody(ident)
            }
        return response.status == HttpStatusCode.NoContent
    }
}
