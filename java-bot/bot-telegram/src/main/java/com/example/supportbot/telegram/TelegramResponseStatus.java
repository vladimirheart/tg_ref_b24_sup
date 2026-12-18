package com.example.supportbot.telegram;

import org.apache.http.HttpResponse;
import org.apache.http.protocol.HttpContext;
import org.apache.http.protocol.HttpCoreContext;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

/** Preserve HTTP status lost by SDK JSON parsing; do not retain bodies, URLs or credentials. */
final class TelegramResponseStatus implements HttpContext {
    private final HttpContext delegate;
    private final ThreadLocal<Integer> responseCode=new ThreadLocal<>();
    TelegramResponseStatus(HttpContext delegate){this.delegate=delegate==null?new org.apache.http.protocol.BasicHttpContext():delegate;}
    public Object getAttribute(String id){return delegate.getAttribute(id);}
    public Object removeAttribute(String id){return delegate.removeAttribute(id);}
    public void setAttribute(String id,Object value){
        if(HttpCoreContext.HTTP_RESPONSE.equals(id)&&value instanceof HttpResponse response)
            responseCode.set(response.getStatusLine().getStatusCode());
        delegate.setAttribute(id,value);
    }
    <T> T invoke(TelegramEndpointOptions.ApiCall<T> call)throws TelegramApiException {
        responseCode.remove();
        try{return call.run();}
        catch(TelegramApiException failure){
            Integer code=responseCode.get();
            boolean structured=failure instanceof TelegramApiRequestException api&&api.getErrorCode()!=null&&api.getErrorCode()>0;
            if(code!=null&&code>=400&&!structured)throw new HttpStatusFailure(code,failure);
            throw failure;
        }finally{responseCode.remove();}
    }
    private static final class HttpStatusFailure extends TelegramApiRequestException {
        private final int code;
        HttpStatusFailure(int code,TelegramApiException cause){super("Telegram API/прокси HTTP "+code,cause);this.code=code;}
        @Override public Integer getErrorCode(){return code;}
    }
}
