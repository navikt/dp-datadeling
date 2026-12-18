package no.nav.dagpenger.behandling

import com.github.navikt.tbd_libs.rapids_and_rivers.asLocalDate
import com.github.navikt.tbd_libs.rapids_and_rivers.asOptionalLocalDate
import com.github.navikt.tbd_libs.rapids_and_rivers.toUUID
import io.github.oshai.kotlinlogging.KotlinLogging
import tools.jackson.databind.JsonNode
import java.time.LocalDate
import java.util.UUID

/**
 * Tolker som leser behandlingsresultat direkte fra JsonNode uten å gå via
 * fabrikt-genererte DTO-er. Unngår problemer med bakoverkompatibilitet når
 * kontrakten utvides med nye obligatoriske felt — ukjente felt ignoreres stille.
 */
class BehandlingResultatJsonNodeTolker private constructor(
    private val json: JsonNode,
) : BehandlingResultat {
    override val ident: String = json["ident"].asString()
    override val behandlingId: UUID = UUID.fromString(json["behandlingId"].asString())

    override val rettighetsperioder: List<Rettighetsperiode> =
        json["rettighetsperioder"].toList().map { node ->
            object : Rettighetsperiode {
                override val fraOgMed: LocalDate = node["fraOgMed"].asLocalDate()
                override val tilOgMed: LocalDate? = node["tilOgMed"]?.asOptionalLocalDate()
                override val harRett: Boolean = node["harRett"].asBoolean()
            }
        }

    override val rettighetstyper: List<Rettighetstyper> =
        json["opplysninger"]
            .filter { opplysning ->
                UUID.fromString(opplysning["opplysningTypeId"].asString()) in RETTIGHETSTYPE_OPPLYSNINGER.keys
            }.flatMap { opplysning ->
                val type = RETTIGHETSTYPE_OPPLYSNINGER[UUID.fromString(opplysning["opplysningTypeId"].asString())]!!
                opplysning["perioder"]
                    .filter { periode ->
                        periode["verdi"]?.get("verdi")?.asBoolean() == true
                    }.map { periode ->
                        object : Rettighetstyper {
                            override val type: Rettighetstype = type
                            override val fraOgMed: LocalDate =
                                periode["gyldigFraOgMed"]?.asOptionalLocalDate() ?: LocalDate.MIN
                            override val tilOgMed: LocalDate =
                                periode["gyldigTilOgMed"]?.asOptionalLocalDate() ?: LocalDate.MAX
                        }
                    }
            }

    override val beregninger: List<BeregnetDag> by lazy {
        if (json["utbetalinger"] == null) return@lazy emptyList()
        if (json["utbetalinger"].isEmpty) return@lazy emptyList()

        val gjenståendeDagerPerioder =
            json["opplysninger"]
                .find { it["opplysningTypeId"].asString() == GJENSTÅENDE_DAGER_OPPLYSNINGER.toString() }
                ?.get("perioder")
                ?.mapNotNull { periode ->
                    val fraOgMed = periode["gyldigFraOgMed"]?.asOptionalLocalDate() ?: return@mapNotNull null
                    val verdi = periode["verdi"]?.get("verdi")?.asInt() ?: return@mapNotNull null
                    fraOgMed to verdi
                }
                ?: throw TolkeException(
                    "Finner ikke gjenstående dager-opplysning (mangler opplysningTypeId $GJENSTÅENDE_DAGER_OPPLYSNINGER)",
                    behandlingId,
                )

        json["utbetalinger"]?.toList()?.map { utbetaling ->
            object : BeregnetDag {
                override val dato: LocalDate = utbetaling["dato"].asLocalDate()
                override val sats: Int = utbetaling["sats"].asInt()
                override val utbetaling: Int = utbetaling["utbetaling"].asInt()
                override val gjenståendeDager: Int =
                    gjenståendeDagerPerioder
                        .filter { (fraOgMed, _) -> !fraOgMed.isAfter(dato) }
                        .maxByOrNull { (fraOgMed, _) -> fraOgMed }
                        ?.second
                        ?: innvilgetDager().also {
                            logger.warn {
                                "Finner ikke gjenstående dager for dato $dato — ingen perioder starter på eller før denne datoen"
                            }
                        }
            }
        } ?: emptyList()
    }

    override val gjenståendeSanksjon: Int? get() = laveste(GJENSTÅENDE_SANKSJON_OPPLYSNING)
    override val gjenståendeTidsbegrensetBortfall: Int? get() = laveste(GJENSTÅENDE_TIDSBEGRENSET_BORTFALL_OPPLYSNING)

    override val dagpengeperiode: Int? get() = laveste(DAGPENGEPERIODE)
    override val antallBarn: List<Periodisert<Int>> get() = periodisert(ANTALL_BARN_OPPLYSNING) { it.takeIf(JsonNode::isNumber)?.asInt() }
    override val dagsats: List<Periodisert<Int>> get() = periodisert(SATS_OPPLYSNING) { it.takeIf(JsonNode::isNumber)?.asInt() }
    override val fastsattVanligArbeidstid: List<Periodisert<Double>>
        get() = periodisert(FASTSATT_VANLIG_ARBEIDSTID_OPPLYSNING) { it.takeIf(JsonNode::isNumber)?.asDouble() }

    private fun <T : Any> periodisert(
        opplysningTypeId: UUID,
        tolkVerdi: (JsonNode) -> T?,
    ): List<Periodisert<T>> =
        json["opplysninger"]
            ?.find { it["opplysningTypeId"].asString() == opplysningTypeId.toString() }
            ?.get("perioder")
            ?.mapNotNull { periode ->
                val verdi = periode["verdi"]?.get("verdi")?.let(tolkVerdi) ?: return@mapNotNull null
                Periodisert(periode["gyldigFraOgMed"]?.asOptionalLocalDate(), periode["gyldigTilOgMed"]?.asOptionalLocalDate(), verdi)
            }?.sortedBy { it.fraOgMed ?: LocalDate.MIN }
            .orEmpty()

    private fun laveste(opplysningTypeId: UUID): Int? =
        json["opplysninger"]
            ?.find { it["opplysningTypeId"].asString() == opplysningTypeId.toString() }
            ?.get("perioder")
            ?.mapNotNull { it["verdi"]?.get("verdi")?.takeIf { verdi -> verdi.isNumber }?.asInt() }
            ?.minOrNull()

    // Fallback for behandlinger hvor vi ikke har satt gjenstående dager for dager som ikke førte til forbruk
    private fun innvilgetDager(): Int =
        json["opplysninger"]
            .firstOrNull { it["opplysningTypeId"].asString().toUUID() == INNVILGET_ANTALL_DAGER_OPPLYSNING }
            ?.let { opplysning ->
                opplysning["perioder"].firstOrNull()?.let { periode ->
                    periode["verdi"]["verdi"].asInt()
                }
            } ?: throw IllegalStateException("Finner ikke antall innvilgede dager")

    companion object {
        private val RETTIGHETSTYPE_OPPLYSNINGER =
            mapOf(
                UUID.fromString("0194881f-9444-7a73-a458-0af81c034d8a") to Rettighetstype.ORDINÆR,
                UUID.fromString("0194881f-9444-7a73-a458-0af81c034d86") to Rettighetstype.PERMITTERING,
                // UUID.fromString("0194881f-9444-7a73-a458-0af81c034d87") to Rettighetstype.LØNNSGARANTI,
                UUID.fromString("0194881f-9444-7a73-a458-0af81c034d88") to Rettighetstype.FISK,
            )

        private val DAGPENGEPERIODE = UUID.fromString("0194881f-943d-77a7-969c-147999f15459")
        private val GJENSTÅENDE_DAGER_OPPLYSNINGER = UUID.fromString("01992956-e349-76b1-8f68-c9d481df3a32")
        private val GJENSTÅENDE_SANKSJON_OPPLYSNING = UUID.fromString("76d9c243-228b-4359-9550-1ebbb7ba5cb5")
        private val GJENSTÅENDE_TIDSBEGRENSET_BORTFALL_OPPLYSNING = UUID.fromString("019df7d6-5159-7290-b8a1-9fc9edc58579")
        private val ANTALL_BARN_OPPLYSNING = UUID.fromString("0194881f-9428-74d5-b160-f63a4c61a23c")
        private val SATS_OPPLYSNING = UUID.fromString("0194881f-9428-74d5-b160-f63a4c61a24f")
        private val FASTSATT_VANLIG_ARBEIDSTID_OPPLYSNING = UUID.fromString("0194881f-9435-72a8-b1ce-9575cbc2a76c")
        private val INNVILGET_ANTALL_DAGER_OPPLYSNING = UUID.fromString("0194881f-943d-77a7-969c-147999f15457")
        private val logger = KotlinLogging.logger { }

        fun fra(jsonNode: JsonNode): BehandlingResultatJsonNodeTolker = BehandlingResultatJsonNodeTolker(jsonNode)
    }
}

class TolkeException(
    melding: String,
    behandlingId: UUID,
) : RuntimeException("$melding. Behandlingid $behandlingId")
