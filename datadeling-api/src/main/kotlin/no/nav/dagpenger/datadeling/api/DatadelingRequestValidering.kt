package no.nav.dagpenger.datadeling.api

import io.ktor.server.application.ApplicationCall
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.request.receive
import no.nav.dagpenger.datadeling.models.DatadelingRequestDTO

private val PERSONIDENT_MØNSTER = Regex("[0-9]{11}")

// Meldingen inneholder aldri verdien som ble sendt inn, siden den er en personident.
fun DatadelingRequestDTO.valider(): DatadelingRequestDTO {
    if (!PERSONIDENT_MØNSTER.matches(personIdent)) {
        throw BadRequestException("personIdent må bestå av akkurat 11 sifre")
    }
    return this
}

suspend fun ApplicationCall.receiveDatadelingRequest(): DatadelingRequestDTO = receive<DatadelingRequestDTO>().valider()
