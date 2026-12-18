package com.example.supportbot.telegram;

import org.telegram.telegrambots.bots.DefaultBotOptions;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;

/** Only repeatable questionnaire prompts; never wrap registration, replies or receipts. */
final class TelegramPromptDelivery {
    private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(TelegramPromptDelivery.class);

    static <T> T send(DefaultBotOptions options, TelegramEndpointOptions.ApiCall<T> call) throws TelegramApiException {
        String initial=options.getBaseUrl();
        try { return attempt(call,1); }
        catch (TelegramApiException failure) {
            // The sender has already changed route. Never retry a rejection or loop on the same endpoint.
            // A repeated system question is tolerable; customer/operator messages must not use this path.
            if (!(options instanceof TelegramEndpointOptions) || !TelegramEndpointOptions.transientFailure(failure)
                    || initial.equals(options.getBaseUrl())) throw failure;
            LOG.warn("Повтор вопроса опросника после переключения маршрута: {}",TelegramEndpointOptions.describe(failure));
            return attempt(call,2);
        }
    }

    private static <T> T attempt(TelegramEndpointOptions.ApiCall<T> call,int number) throws TelegramApiException {
        long start=System.nanoTime();String outcome="failed";int code=0;
        try { T result=call.run();outcome="confirmed";return result; }
        catch (org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException failure) {
            if(failure.getErrorCode()!=null)code=failure.getErrorCode();
            throw failure;
        } finally {
            LOG.info("bot_stage stage=question_prompt platform=telegram attempt={} outcome={} api_code={} elapsed_ms={}",
                    number,outcome,code,(System.nanoTime()-start)/1_000_000);
        }
    }
}
