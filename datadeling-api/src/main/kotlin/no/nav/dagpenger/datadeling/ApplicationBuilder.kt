package no.nav.dagpenger.datadeling

import com.github.navikt.tbd_libs.kafka.AivenConfig
import com.github.navikt.tbd_libs.kafka.ConsumerProducerFactory
import com.github.navikt.tbd_libs.rapids_and_rivers_api.RapidsConnection
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import no.nav.dagpenger.behandling.BehandlingResultatMottak
import no.nav.dagpenger.behandling.BehandlingResultatRepositoryMedTolker
import no.nav.dagpenger.behandling.BeregningerService
import no.nav.dagpenger.behandling.DagpengestatusRepository
import no.nav.dagpenger.behandling.DagpengestatusService
import no.nav.dagpenger.behandling.OboDagpengerStatusKonsument
import no.nav.dagpenger.behandling.PerioderService
import no.nav.dagpenger.behandling.SammensattKonsument
import no.nav.dagpenger.behandling.arena.ProxyClientArena
import no.nav.dagpenger.datadeling.api.SakService
import no.nav.dagpenger.datadeling.api.Tilgangsmaskin
import no.nav.dagpenger.datadeling.api.datadelingApi
import no.nav.dagpenger.datadeling.api.ressurs.LeaderElector
import no.nav.dagpenger.datadeling.api.ressurs.RessursDao
import no.nav.dagpenger.datadeling.api.ressurs.RessursService
import no.nav.dagpenger.datadeling.db.BehandlingResultatRepositoryPostgresql
import no.nav.dagpenger.datadeling.db.PostgresDataSourceBuilder.runMigration
import no.nav.dagpenger.datadeling.db.SøknadBehandlingGrafPostgresql
import no.nav.dagpenger.datadeling.db.SøknadRepositoryPostgresql
import no.nav.dagpenger.datadeling.db.SøknadsbehandlingRepositoryPostgresql
import no.nav.dagpenger.meldekort.DpMeldekortClient
import no.nav.dagpenger.meldekort.MeldekortService
import no.nav.dagpenger.meldekort.MeldepliktAdapterClient
import no.nav.dagpenger.søknad.SøknadMottak
import no.nav.dagpenger.søknad.SøknadRepository
import no.nav.dagpenger.søknad.SøknadsbehandlingAvbruttMottak
import no.nav.dagpenger.søknad.SøknadsbehandlingFerdigMottak
import no.nav.dagpenger.søknad.SøknadsbehandlingOpprettetMottak
import no.nav.helse.rapids_rivers.RapidApplication

private val log = KotlinLogging.logger {}

internal class ApplicationBuilder(
    configuration: Map<String, String>,
) : RapidsConnection.StatusListener {
    private val behandlingResultatRepositoryPostgresql = BehandlingResultatRepositoryPostgresql()
    private val config = Config.appConfig
    private val dpMeldekortClient = DpMeldekortClient(Config.dpMeldekortUrl, Config.dpMeldekortTokenProvider)
    private val meldepliktAdapterClient = MeldepliktAdapterClient(Config.dpMeldepliktAdapterUrl, Config.dpMeldepliktAdapterTokenProvider)
    private val proxyClient = ProxyClientArena(Config.dpProxyUrl, Config.dpProxyTokenProvider)

    private val tolker = BehandlingResultatRepositoryMedTolker(behandlingResultatRepositoryPostgresql)

    private val perioderService = PerioderService(proxyClient, tolker)
    private val beregningerService = BeregningerService(proxyClient, tolker)
    private val dagpengestatusService = DagpengestatusService(DagpengestatusRepository(behandlingResultatRepositoryPostgresql))
    private val meldekortService = MeldekortService(dpMeldekortClient, meldepliktAdapterClient)
    private val søknadRepository: SøknadRepository = SøknadRepositoryPostgresql()
    private val søknadsbehandlingRepository = SøknadsbehandlingRepositoryPostgresql()
    private val sakService = SakService(tolker, meldekortService, SøknadBehandlingGrafPostgresql(tolker))
    private val leaderElector = LeaderElector(config)
    private val ressursDao = RessursDao()
    private val ressursService = RessursService(ressursDao, leaderElector, config.ressurs)
    private val tilgangsmaskin = Tilgangsmaskin()
    private val consumerProducerFactory = ConsumerProducerFactory(AivenConfig.default)
    private val rapidsConnection =
        RapidApplication
            .create(
                configuration,
                consumerProducerFactory = consumerProducerFactory,
                builder = {
                    withKtorModule {
                        datadelingApi(
                            config = config,
                            perioderService = perioderService,
                            meldekortService = meldekortService,
                            beregningerService = beregningerService,
                            dagpengestatusService = dagpengestatusService,
                            ressursService = ressursService,
                            sakService = sakService,
                            tilgangsmaskin = tilgangsmaskin,
                        )
                    }
                },
            ).apply {
                // todo: Denne bør fjernes - Vi må høre Team innbyggerflate
                SøknadMottak(this, søknadRepository)
                SøknadsbehandlingOpprettetMottak(this, søknadsbehandlingRepository)
                SøknadsbehandlingFerdigMottak(this, søknadsbehandlingRepository)
                SøknadsbehandlingAvbruttMottak(this, søknadsbehandlingRepository)
                BehandlingResultatMottak(
                    rapidsConnection = this,
                    behandlingResultatRepository = behandlingResultatRepositoryPostgresql,
                    konsument =
                        SammensattKonsument(
                            OboDagpengerStatusKonsument(
                                consumerProducerFactory.createProducer(),
                                Config.obotopic,
                                objectMapper,
                            ),
                        ),
                )
            }

    init {
        rapidsConnection.register(this)
    }

    fun start() {
        rapidsConnection.start()
        startRessursRydder()
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun startRessursRydder() {
        GlobalScope.launch {
            ressursService.scheduleRessursCleanup()
        }
    }

    override fun onStartup(rapidsConnection: RapidsConnection) {
        log.info { "Starter dp-datadeling" }
        runMigration().takeIf { it > 0 }?.let {
            log.info { "Migrerte database (dp-datadeling) antall migreringer: $it" }
        }
    }
}
