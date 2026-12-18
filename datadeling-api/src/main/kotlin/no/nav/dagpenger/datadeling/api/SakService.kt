package no.nav.dagpenger.datadeling.api

import no.nav.dagpenger.behandling.BehandlingResultatRepositoryMedTolker
import no.nav.dagpenger.behandling.Sak
import no.nav.dagpenger.behandling.SakStatus
import no.nav.dagpenger.behandling.gjelderPå
import no.nav.dagpenger.behandling.overlapper
import no.nav.dagpenger.behandling.tilDTO
import no.nav.dagpenger.datadeling.models.DatadelingRequestDTO
import no.nav.dagpenger.datadeling.models.GjenstaaendeDTO
import no.nav.dagpenger.datadeling.models.MeldekortDTO
import no.nav.dagpenger.datadeling.models.OpplysningerDTO
import no.nav.dagpenger.datadeling.models.OpplysningerEnkeltdagDTO
import no.nav.dagpenger.datadeling.models.OpplysningerPerioderDTO
import no.nav.dagpenger.datadeling.models.PeriodisertDesimaltallDTO
import no.nav.dagpenger.datadeling.models.PeriodisertHeltallDTO
import no.nav.dagpenger.datadeling.models.RettighetsperiodeDTO
import no.nav.dagpenger.datadeling.models.SakAvsluttetDTO
import no.nav.dagpenger.datadeling.models.SakDTO
import no.nav.dagpenger.datadeling.models.SakInkluderDTO
import no.nav.dagpenger.datadeling.models.SakLoependeDTO
import no.nav.dagpenger.datadeling.models.SakTilBehandlingDTO
import no.nav.dagpenger.datadeling.models.SoknadDTO
import no.nav.dagpenger.datadeling.models.SoknadTilstandDTO
import no.nav.dagpenger.meldekort.MeldekortService
import no.nav.dagpenger.søknad.SøknadBehandlingGraf
import no.nav.dagpenger.søknad.modell.Søknadsbehandling
import no.nav.dagpenger.søknad.modell.SøknadsbehandlingTilstand
import no.nav.dagpenger.søknad.modell.sistePerSøknad
import java.time.LocalDate
import java.util.UUID

/**
 * En sak er en behandlingskjede (sakId). Både behandlingsresultat og søknadsbehandling_opprettet åpner en sak, og alle saker vises.
 * `søknader` fylles med alle søknadsbehandlinger i saken (nyeste først) med include=søknader, ellers utelates feltet. innsendt er soknad.dato_innsendt
 * (innsending_ferdigstilt), eller @opprettet fra søknadsbehandling_opprettet hvis innsendingen ikke er registrert. Tilstand
 * kommer fra soknadsbehandling, og utfall er førteTil fra søknadsbehandling_ferdig. En søknad uten soknadsbehandling-rad er
 * Innsendt, men har ikke sak_id og vises derfor ikke i sak-lister.
 *
 * Status: gjeldende eller åpen harRett-periode i siste behandling gir Løpende, og når alle harRett-perioder er slutt gir
 * det Avsluttet (se Sak). En sak uten harRett-perioder er også Avsluttet når ingen søknad er Innsendt eller UnderBehandling
 * (avslag, avbrutte/trukne søknader). Alt annet er TilBehandling: en søknad venter på behandling, eller det finnes bare
 * fremtidige perioder.
 */
class SakService(
    private val behandlinger: BehandlingResultatRepositoryMedTolker,
    private val meldekortService: MeldekortService,
    private val søknadBehandlingGraf: SøknadBehandlingGraf,
) {
    suspend fun hentSaker(
        request: DatadelingRequestDTO,
        inkluder: Set<SakInkluderDTO>,
        dato: LocalDate?,
    ): List<SakDTO> {
        val saker = behandlinger.hentSaker(request.personIdent)
        val søknadsbehandlingerPerSak =
            søknadBehandlingGraf
                .søknaderForPerson(request.personIdent)
                .flatMap { it.søknadsbehandlinger }
                .filter {
                    it.sakId != null
                }.groupBy { it.sakId!! }

        val medResultat = saker.map { it.tilDTO(inkluder, dato, søknadsbehandlingerPerSak[it.sakId].orEmpty()) }
        val barePåSøknad =
            søknadsbehandlingerPerSak
                .filterKeys { sakId -> saker.none { it.sakId == sakId } }
                .map { (sakId, søknadsbehandlinger) -> sakUtenResultat(sakId, søknadsbehandlinger, inkluder) }
        return medResultat + barePåSøknad
    }

    suspend fun hentSak(
        sakId: UUID,
        inkluder: Set<SakInkluderDTO>,
        dato: LocalDate?,
    ): Pair<SakDTO, String>? {
        val søknadsbehandlinger = søknadBehandlingGraf.søknaderForSak(sakId).flatMap { it.søknadsbehandlinger }
        return behandlinger.hentSak(sakId)?.let {
            it.tilDTO(inkluder, dato, søknadsbehandlinger) to it.ident
        } ?: søknadsbehandlinger.takeIf { it.isNotEmpty() }?.let {
            sakUtenResultat(sakId, it, inkluder) to it.first().ident
        }
    }

    private fun List<Søknadsbehandling>.tilDTO() =
        sistePerSøknad().sortedByDescending { it.innsendt }.map {
            SoknadDTO(
                soknadId = it.søknadId,
                innsendt = it.innsendt,
                tilstand = it.tilstand.tilDTO(),
                utfall = it.utfall,
            )
        }

    private fun SøknadsbehandlingTilstand.tilDTO() =
        when (this) {
            SøknadsbehandlingTilstand.Innsendt -> SoknadTilstandDTO.INNSENDT
            SøknadsbehandlingTilstand.UnderBehandling -> SoknadTilstandDTO.UNDER_BEHANDLING
            SøknadsbehandlingTilstand.Ferdig -> SoknadTilstandDTO.FERDIG
            SøknadsbehandlingTilstand.Avbrutt -> SoknadTilstandDTO.AVBRUTT
        }

    private fun sakUtenResultat(
        sakId: UUID,
        søknadsbehandlinger: List<Søknadsbehandling>,
        inkluder: Set<SakInkluderDTO>,
    ): SakDTO {
        val søknader = if (SakInkluderDTO.SØKNADER in inkluder) søknadsbehandlinger.tilDTO() else null
        val meldekort = if (SakInkluderDTO.MELDEKORT in inkluder) emptyList<MeldekortDTO>() else null
        return if (søknadsbehandlinger.harSøknadUnderBehandling()) {
            SakTilBehandlingDTO(sakId = sakId, søknader = søknader, meldekort = meldekort)
        } else {
            SakAvsluttetDTO(
                sakId = sakId,
                søknader = søknader,
                meldekort = meldekort,
                rettighetsperioder = emptyList(),
                sistEndret = søknadsbehandlinger.maxOf { it.sistEndret ?: it.innsendt },
            )
        }
    }

    private fun List<Søknadsbehandling>.harSøknadUnderBehandling() =
        sistePerSøknad().any {
            it.tilstand == SøknadsbehandlingTilstand.Innsendt || it.tilstand == SøknadsbehandlingTilstand.UnderBehandling
        }

    private suspend fun Sak.tilDTO(
        inkluder: Set<SakInkluderDTO>,
        dato: LocalDate?,
        søknadsbehandlinger: List<Søknadsbehandling>,
    ): SakDTO {
        val søknader = if (SakInkluderDTO.SØKNADER in inkluder) søknadsbehandlinger.tilDTO() else null
        val meldekort = if (SakInkluderDTO.MELDEKORT in inkluder) hentMeldekort() else null
        val beregninger = if (SakInkluderDTO.BEREGNINGER in inkluder) beregninger.map { it.tilDTO() } else null
        val opplysninger = if (SakInkluderDTO.OPPLYSNINGER in inkluder) opplysninger(dato) else null

        return when (status(søknadsbehandlinger.harSøknadUnderBehandling())) {
            SakStatus.TIL_BEHANDLING -> {
                SakTilBehandlingDTO(sakId = sakId, søknader = søknader, meldekort = meldekort)
            }

            SakStatus.LOEPENDE -> {
                SakLoependeDTO(
                    sakId = sakId,
                    søknader = søknader,
                    meldekort = meldekort,
                    beregninger = beregninger,
                    opplysninger = opplysninger,
                    rettighetsperioder = rettighetsperioderDTO(dato),
                    gjenstående = gjenstående(),
                    dagpengeperiode = dagpengeperiode ?: error("Dagpenge periode skal ikke kunne være null"),
                    sistEndret = sistEndret,
                )
            }

            SakStatus.AVSLUTTET -> {
                SakAvsluttetDTO(
                    sakId = sakId,
                    søknader = søknader,
                    meldekort = meldekort,
                    beregninger = beregninger,
                    opplysninger = opplysninger,
                    rettighetsperioder = rettighetsperioderDTO(dato),
                    sistEndret = sistEndret,
                )
            }
        }
    }

    // Uten dato alle periodene, med dato bare verdien som gjelder på datoen
    private fun Sak.opplysninger(dato: LocalDate?): OpplysningerDTO =
        if (dato == null) {
            OpplysningerPerioderDTO(
                antallBarn = antallBarn.map { PeriodisertHeltallDTO(it.fraOgMed, it.tilOgMed, it.verdi) },
                dagsats = dagsats.map { PeriodisertHeltallDTO(it.fraOgMed, it.tilOgMed, it.verdi) },
                fastsattVanligArbeidstid =
                    fastsattVanligArbeidstid.map { PeriodisertDesimaltallDTO(it.fraOgMed, it.tilOgMed, it.verdi) },
            )
        } else {
            OpplysningerEnkeltdagDTO(
                gjelderFor = dato,
                antallBarn = antallBarn.gjelderPå(dato),
                dagsats = dagsats.gjelderPå(dato),
                fastsattVanligArbeidstid = fastsattVanligArbeidstid.gjelderPå(dato),
            )
        }

    private fun Sak.gjenstående(): GjenstaaendeDTO? =
        listOf(gjenståendeDager, gjenståendeSanksjon, gjenståendeTidsbegrensetBortfall)
            .takeIf { alle -> alle.any { it != null } }
            ?.let {
                GjenstaaendeDTO(
                    dager = gjenståendeDager,
                    sanksjon = gjenståendeSanksjon,
                    tidsbegrensetBortfall = gjenståendeTidsbegrensetBortfall,
                )
            }

    private fun Sak.rettighetsperioderDTO(dato: LocalDate?) =
        (
            dato?.let {
                rettighetsperioderPå(it)
            } ?: rettighetsperioder
        ).map { RettighetsperiodeDTO(fraOgMed = it.fraOgMed, tilOgMed = it.tilOgMed, harRett = it.harRett) }

    // Meldekort har ingen sakstilknytning, så de avgrenses til overlapp med sakens periode
    private suspend fun Sak.hentMeldekort(): List<MeldekortDTO> {
        val fraOgMed = fraOgMed ?: return emptyList()
        val sakensPeriode = fraOgMed..(tilOgMed ?: LocalDate.MAX)
        return meldekortService
            .hentMeldekort(DatadelingRequestDTO(personIdent = ident, fraOgMedDato = fraOgMed, tilOgMedDato = tilOgMed))
            .filter { (it.periode.fraOgMed..it.periode.tilOgMed) overlapper sakensPeriode }
            .sortedByDescending { it.periode.fraOgMed }
    }
}
