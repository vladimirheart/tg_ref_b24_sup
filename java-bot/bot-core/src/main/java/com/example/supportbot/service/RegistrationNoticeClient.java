package com.example.supportbot.service;

import com.example.supportbot.config.IntegrationPanelApiProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import org.springframework.stereotype.Service;

/** An uncached, signed version proof. An old/unavailable parent retains the V1 behavior. */
@Service
public class RegistrationNoticeClient {
    private static final org.slf4j.Logger log=org.slf4j.LoggerFactory.getLogger(RegistrationNoticeClient.class);
    private final IntegrationPanelApiProperties properties;
    private final PanelApiRequestHeadersFactory headers;
    private final ObjectMapper mapper;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    public RegistrationNoticeClient(IntegrationPanelApiProperties properties,PanelApiRequestHeadersFactory headers,ObjectMapper mapper){this.properties=properties;this.headers=headers;this.mapper=mapper;}
    public boolean supports(long channel){
        if(!properties.isConfigured()||channel<=0)return false;
        long start=System.nanoTime();boolean supported=false;
        try{
            URI uri=URI.create(properties.getBaseUrl().replaceAll("/+$","")+"/internal/api/bot/channels/"+channel+"/delivery-capabilities");
            var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(1)).GET();headers.apply(request::header,"GET",uri,null,null);
            var response=http.send(request.build(),HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if(response.statusCode()!=200)return false;
            com.fasterxml.jackson.databind.JsonNode body=mapper.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(response.body());
            supported=body!=null&&body.path("channelId").isIntegralNumber()&&body.path("channelId").canConvertToLong()&&body.path("channelId").longValue()==channel
                &&body.path("registrationNotices").isIntegralNumber()&&body.path("registrationNotices").canConvertToInt()&&body.path("registrationNotices").intValue()==2;
            return supported;
        }catch(InterruptedException stopped){Thread.currentThread().interrupt();return false;}
        catch(java.io.IOException|RuntimeException unavailable){return false;}
        finally{log.info("bot_stage stage=registration_capability channel={} supported={} elapsed_ms={}",channel,supported,(System.nanoTime()-start)/1_000_000);}
    }
}
