package no.nav.dagpenger.datadeling.api

import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import no.nav.dagpenger.behandling.BeregningerService
import no.nav.dagpenger.behandling.PerioderService
import no.nav.dagpenger.datadeling.api.TestApplication.issueAzureToken
import no.nav.dagpenger.datadeling.api.TestApplication.issueMaskinportenToken
import no.nav.dagpenger.datadeling.api.TestApplication.testEndepunkter
import no.nav.dagpenger.datadeling.api.config.Tilgangsrolle
import no.nav.dagpenger.datadeling.api.ressurs.RessursService
import no.nav.dagpenger.datadeling.objectMapper
import no.nav.dagpenger.datadeling.testPost
import no.nav.dagpenger.datadeling.testutil.enDatadelingRequest
import no.nav.dagpenger.datadeling.testutil.enDatadelingResponse
import no.nav.dagpenger.meldekort.MeldekortService
import kotlin.test.Test
import kotlin.test.assertEquals

class DatadelingRequestValidationTest {
    @Test
    fun `returnerer 400 uten tjenestekall ved ugyldig personIdent på alle datadeling-endepunkter`() {
        val perioderService = mockk<PerioderService>()
        val meldekortService = mockk<MeldekortService>()
        val beregningerService = mockk<BeregningerService>()
        val ressursService = mockk<RessursService>()
        val sakService = mockk<SakService>()
        val tilgangsmaskin = mockk<Tilgangsmaskin>()

        testEndepunkter(
            perioderService = perioderService,
            meldekortService = meldekortService,
            beregningerService = beregningerService,
            ressursService = ressursService,
            sakService = sakService,
            tilgangsmaskin = tilgangsmaskin,
        ) {
            val azureToken = issueAzureToken(azpRoles = Tilgangsrolle.entries.map { it.name })
            val endepunkter =
                listOf(
                    "perioder" to azureToken,
                    "meldekort" to azureToken,
                    "beregninger" to azureToken,
                    "saker" to azureToken,
                    "periode" to issueMaskinportenToken(),
                )
            val ugyldigeIdenter =
                listOf(
                    "",
                    "1234567890",
                    "123456789012",
                    "1234567890a",
                    "12345 78901",
                    " 12345678901",
                    "12345678901 ",
                    "12345678901\n",
                    "\u0661".repeat(11),
                )

            endepunkter.forEach { (endepunkt, token) ->
                ugyldigeIdenter.forEach { ident ->
                    val response =
                        client.testPost(
                            "/dagpenger/datadeling/v1/$endepunkt",
                            enDatadelingRequest(fnr = ident),
                            token,
                        )
                    assertEquals(HttpStatusCode.BadRequest, response.status, "Endepunkt: $endepunkt")
                }
            }
        }

        verify {
            listOf(perioderService, meldekortService, beregningerService, ressursService, sakService, tilgangsmaskin) wasNot Called
        }
    }

    @Test
    fun `godtar personIdent med akkurat 11 sifre inkludert innledende nuller`() {
        val perioderService = mockk<PerioderService>()
        testEndepunkter(perioderService = perioderService) {
            val token = issueAzureToken(azpRoles = listOf(Tilgangsrolle.rettighetsperioder.name))
            listOf("00000000000", "12345678901").forEach { ident ->
                val request = enDatadelingRequest(fnr = ident)
                coEvery { perioderService.hentDagpengeperioder(request) } returns enDatadelingResponse(fnr = ident)

                val response = client.testPost("/dagpenger/datadeling/v1/perioder", request, token)

                assertEquals(HttpStatusCode.OK, response.status)
            }
        }
    }
}
