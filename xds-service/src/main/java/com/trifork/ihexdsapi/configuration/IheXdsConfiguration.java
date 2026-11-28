package com.trifork.ihexdsapi.configuration;

import com.trifork.ihexdsapi.dao.CacheRequestResponseHandle;
import com.trifork.ihexdsapi.dao.CredentialRepository;
import com.trifork.ihexdsapi.dgws.CredentialService;
import com.trifork.ihexdsapi.dgws.DgwsService;
import com.trifork.ihexdsapi.dgws.StsService;
import com.trifork.ihexdsapi.dgws.impl.CredentialServiceImpl;
import com.trifork.ihexdsapi.dgws.impl.StsServiceImpl;
import com.trifork.ihexdsapi.interceptors.CachedSoapLogSender;
import com.trifork.ihexdsapi.service.*;
import com.trifork.ihexdsapi.service.impl.*;
import org.apache.cxf.endpoint.Client;
import org.apache.cxf.ext.logging.LoggingFeature;
import org.apache.cxf.frontend.ClientProxy;
import org.openehealth.ipf.commons.ihe.ws.JaxWsClientFactory;
import org.openehealth.ipf.commons.ihe.xds.XDS;
import org.openehealth.ipf.commons.ihe.xds.iti18.Iti18PortType;
import org.openehealth.ipf.commons.ihe.xds.iti41.Iti41PortType;
import org.openehealth.ipf.commons.ihe.xds.iti43.Iti43PortType;
import org.openehealth.ipf.commons.ihe.xds.iti57.Iti57PortType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.web.context.annotation.RequestScope;

@Configuration
@Import(StorageConfiguration.class)
@org.springframework.boot.context.properties.EnableConfigurationProperties({
    RegistryProperties.class,
    SubmissionProperties.class,
    TypeCodeProperties.class,
    FormatCodeProperties.class,
    HsuidOrganisationProperties.class
})
public class IheXdsConfiguration {
    @Value("${XDS_TIMEOUT_SECONDS:45}")
    private int timeoutSeconds = 45;

    // HSUID calling-system attributes; the defaults are the historical test-bench values.
    @Value("${xds.hsuid.system.owner-name:Test}")
    private String hsuidSystemOwnerName = "Test";

    @Value("${xds.hsuid.system.name:Test}")
    private String hsuidSystemName = "Test";

    @Value("${xds.hsuid.system.version:1.0}")
    private String hsuidSystemVersion = "1.0";

    @Value("${xds.hsuid.system.responsible-organisation:TestOrg}")
    private String hsuidResponsibleOrganisation = "TestOrg";

    private final java.util.List<Client> clients = new java.util.ArrayList<>();

    /**
     * Strong references to the JAX-WS port proxies. CXF's {@code ClientProxy} destroys its client
     * from {@code finalize()}, so an unreferenced port would be torn down by the finalizer thread
     * concurrently with {@link #destroyClients()}. {@code ClientImpl.destroy()} is not safe to run
     * concurrently and fails with a NullPointerException.
     */
    private final java.util.List<Object> ports = new java.util.ArrayList<>();

    private void register(Object port) {
        synchronized (clients) {
            ports.add(port);
            clients.add(ClientProxy.getClient(port));
        }
    }

    /**
     * Destroys every registered client exactly once. Safe to call repeatedly, and a client that CXF
     * has already torn down (for example during bus shutdown) must not stop the others from being
     * released.
     */
    @jakarta.annotation.PreDestroy
    public void destroyClients() {
        java.util.List<Client> pending;
        synchronized (clients) {
            pending = new java.util.ArrayList<>(clients);
            clients.clear();
            // Released only after the explicit destroy below, so the finalizer cannot race it.
        }
        pending.forEach(IheXdsConfiguration::destroyQuietly);
        synchronized (clients) {
            ports.clear();
        }
    }

    private static void destroyQuietly(Client client) {
        try {
            client.destroy();
        } catch (RuntimeException e) {
            if (LOGGER.isWarnEnabled()) {
                LOGGER.warn(
                        "CXF client was already destroyed or failed to close: {}", e.toString());
            }
        }
    }

    @Value("${STSURL}")
    private String stsUrl;

    private static Logger LOGGER = LoggerFactory.getLogger(IheXdsConfiguration.class);

    @Value("${xdsIti18Endpoint}")
    private String xdsIti18Endpoint;

    @Value("${xdsIti43Endpoint}")
    private String xdsIti43Endpoint;

    // Codes

    @Value("${type.code.scheme}")
    private String typeCodeScheme;

    @Value("${format.code.scheme}")
    private String formatCodeScheme;

    @Value("${event.code.scheme.codes}")
    private String eventCodeSchemeCodes;

    @Value("${event.code.scheme.names}")
    private String eventCodeSchemeNames;

    @Value("${healthcarefacilitytype.code.scheme}")
    private String healthcareFacilityTypeCodeScheme;

    @Value("${practicesetting.code.scheme}")
    private String practicesettingCodeScheme;

    @Value("${class.code.scheme}")
    private String classCodeScheme;

    // Dropdown lists

    @Value("${format.code.codes}")
    private String formatCodeCodes;

    @Value("${format.code.names}")
    private String formatCodeNames;

    @Value("${class.code.codes}")
    private String classCodeCodes;

    @Value("${class.code.names}")
    private String classCodeNames;

    @Value("${healthcarefacilitytype.code.codes}")
    private String healthcareFacilityTypeCodeCodes;

    @Value("${healthcarefacilitytype.code.names}")
    private String healthcareFacilityTypeCodeNames;

    @Value("${practicesetting.code.codes}")
    private String practiceSettingCodeCodes;

    @Value("${practicesetting.code.names}")
    private String practiceSettingCodeNames;

    @Value("${type.code.codes}")
    private String typeCodeCodes;

    @Value("${type.code.names}")
    private String typeCodeNames;

    com.trifork.ihexdsapi.dgws.HsuidSystem hsuidSystem() {
        return new com.trifork.ihexdsapi.dgws.HsuidSystem(
                hsuidSystemOwnerName,
                hsuidSystemName,
                hsuidSystemVersion,
                hsuidResponsibleOrganisation);
    }

    @Bean
    public StsService stsService(HsuidOrganisationProperties organisation) {
        return new StsServiceImpl(
                stsUrl, Math.multiplyExact(timeoutSeconds, 1000), organisation, hsuidSystem());
    }

    @Bean
    public CredentialService credentialService(
            CredentialRepository credentialRepository,
            @Value("${xds.vault.password:}") String vaultPassword) {
        return new CredentialServiceImpl(credentialRepository, vaultPassword);
    }

    @Bean
    public DgwsService dgwsService(CredentialService credentialService, StsService stsService) {
        return new DgwsServiceImpl(stsService, credentialService);
    }

    @Bean
    public Iti18Service iti18Service(Iti18PortType iti18PortType) {
        return new Iti18ServiceImpl(iti18PortType);
    }

    @Bean
    @RequestScope
    public IDContextService idContextService() {
        return new IDContextServiceImpl();
    }

    @Bean
    public Iti18PortType getDocumentRegistryServiceIti18(
            CacheRequestResponseHandle cache, IDContextService ids) {
        return registryClient(xdsIti18Endpoint, cache, ids);
    }

    private Iti18PortType registryClient(
            String endpoint, CacheRequestResponseHandle cache, IDContextService ids) {
        LOGGER.info("Creating Iti18PortType for url: {}", endpoint);

        JaxWsClientFactory<?> xdsClientFactory = clientFactory(XDS.Interactions.ITI_18, endpoint);
        Iti18PortType client = (Iti18PortType) xdsClientFactory.getClient();
        register(client);
        var conduit =
                (org.apache.cxf.transport.http.HTTPConduit)
                        ClientProxy.getClient(client).getConduit();
        conduit.getClient().setConnectionTimeout(timeoutSeconds * 1000L);
        conduit.getClient().setReceiveTimeout(timeoutSeconds * 1000L);
        var logging = new LoggingFeature();
        logging.setLimit(-1); // Preserve complete downloadable ITI-18 messages.
        logging.setSender(new CachedSoapLogSender(cache, ids));
        logging.initialize(ClientProxy.getClient(client), ClientProxy.getClient(client).getBus());
        return client;
    }

    @Bean
    public Iti43PortType getDocumentRepositoryServiceIti43() {
        return retrievalClient(xdsIti43Endpoint);
    }

    private Iti43PortType retrievalClient(String endpoint) {
        LOGGER.info("Creating Iti43PortType for url: {}", endpoint);

        JaxWsClientFactory<?> xdsClientFactory = clientFactory(XDS.Interactions.ITI_43, endpoint);
        Iti43PortType client = (Iti43PortType) xdsClientFactory.getClient();
        register(client);
        var conduit =
                (org.apache.cxf.transport.http.HTTPConduit)
                        ClientProxy.getClient(client).getConduit();
        conduit.getClient().setConnectionTimeout(timeoutSeconds * 1000L);
        conduit.getClient().setReceiveTimeout(timeoutSeconds * 1000L);

        return client;
    }

    private Iti41ServiceImpl submissionService(RegistryProperties.Registry registry) {
        return new Iti41ServiceImpl(
                (Iti41PortType) plainClient(XDS.Interactions.ITI_41, registry.iti41Endpoint()));
    }

    /**
     * Write transactions: no SOAP logging, so documents and patient identifiers are never cached.
     */
    private Object plainClient(XDS.Interactions interaction, String endpoint) {
        LOGGER.info("Creating {} client for url: {}", interaction, endpoint);
        Object client = clientFactory(interaction, endpoint).getClient();
        register(client);
        var conduit =
                (org.apache.cxf.transport.http.HTTPConduit)
                        ClientProxy.getClient(client).getConduit();
        conduit.getClient().setConnectionTimeout(timeoutSeconds * 1000L);
        conduit.getClient().setReceiveTimeout(timeoutSeconds * 1000L);
        return client;
    }

    @Bean
    public Iti43Service iti43Service(Iti43PortType iti43PortType) {
        return new Iti43ServiceImpl(iti43PortType);
    }

    @Bean
    public RegistryRouting registryRouting(
            RegistryProperties properties,
            HsuidOrganisationProperties organisation,
            CredentialService credentials,
            DgwsService dgws,
            Iti18Service search,
            Iti43Service retrieval,
            CacheRequestResponseHandle cache,
            IDContextService ids) {
        if (properties.registries().isEmpty())
            return RegistryRouting.legacy(dgws, search, retrieval);
        var targets = new java.util.ArrayList<RegistryRouting.Target>();
        for (var registry : properties.registries()) {
            var sts =
                    new StsServiceImpl(
                            registry.stsEndpoint(),
                            Math.multiplyExact(timeoutSeconds, 1000),
                            organisation,
                            hsuidSystem());
            targets.add(
                    new RegistryRouting.Target(
                            registry.id(),
                            registry.name(),
                            new DgwsServiceImpl(sts, credentials),
                            new Iti18ServiceImpl(
                                    registryClient(registry.iti18Endpoint(), cache, ids)),
                            new Iti43ServiceImpl(retrievalClient(registry.iti43Endpoint())),
                            registry.stamkort(),
                            registry.canSubmit() ? submissionService(registry) : null,
                            registry.canDeprecate()
                                    ? new Iti57ServiceImpl(
                                            (Iti57PortType)
                                                    plainClient(
                                                            XDS.Interactions.ITI_57,
                                                            registry.iti57Endpoint()))
                                    : null));
        }
        return new RegistryRouting(targets);
    }

    @Bean
    public CodesService codesService(TypeCodeProperties typeCodes, FormatCodeProperties formatCodes)
            throws CodesExecption {
        return new CodesServiceImpl(
                new CodesServiceImpl.CodeListDefinition(
                        typeCodeCodes, typeCodeNames, typeCodeScheme, typeCodes.schemeOverrides()),
                new CodesServiceImpl.CodeListDefinition(
                        formatCodeCodes,
                        formatCodeNames,
                        formatCodeScheme,
                        formatCodes.schemeOverrides()),
                new CodesServiceImpl.CodeListDefinition(
                        eventCodeSchemeCodes, eventCodeSchemeNames, ""),
                new CodesServiceImpl.CodeListDefinition(
                        healthcareFacilityTypeCodeCodes,
                        healthcareFacilityTypeCodeNames,
                        healthcareFacilityTypeCodeScheme),
                new CodesServiceImpl.CodeListDefinition(
                        practiceSettingCodeCodes,
                        practiceSettingCodeNames,
                        practicesettingCodeScheme),
                new CodesServiceImpl.CodeListDefinition(
                        classCodeCodes, classCodeNames, classCodeScheme));
    }

    @Bean
    public ConfigsService configsService() {

        return new ConfigsServiceImpl(stsUrl, xdsIti18Endpoint, xdsIti43Endpoint);
    }

    private JaxWsClientFactory<?> clientFactory(XDS.Interactions interaction, String endpoint) {
        return new JaxWsClientFactory<>(
                interaction.getWsTransactionConfiguration(),
                endpoint,
                null,
                null,
                null,
                java.util.List.of(),
                java.util.Map.of(),
                null,
                null,
                null);
    }
}
