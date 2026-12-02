package com.example.supportbot.max;

import com.example.supportbot.service.QuestionnaireMedia;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;

/** Disk-backed subscriber; deadline, cancellation and declared-length integrity include the complete body. */
final class MaxQuestionnaireDownload {
    private MaxQuestionnaireDownload() {}
    static MaxApiClient.DownloadedQuestionnaireAttachment download(HttpClient client,URI uri,Duration deadline)
            throws IOException,InterruptedException {
        var subscriber=new AtomicReference<LimitedBody>();
        var cancelled=new AtomicBoolean();
        var request=HttpRequest.newBuilder(uri).timeout(deadline).GET().build();
        CompletableFuture<HttpResponse<MaxApiClient.DownloadedQuestionnaireAttachment>> response;
        try {
            response=client.sendAsync(request,info->{var body=new LimitedBody(info);subscriber.set(body);if(cancelled.get())body.cancel();return body;});
        } catch(RuntimeException failure) {cancelled.set(true);cancel(subscriber);throw new IOException("MAX scoped media transport failed");}
        try {
            var completed=response.get(deadline.toMillis(),TimeUnit.MILLISECONDS);
            if(completed==null || completed.body()==null)throw new IOException("MAX scoped media body missing");
            return completed.body();
        } catch(InterruptedException interrupted) {
            cancelled.set(true);response.cancel(true);cancel(subscriber);Thread.currentThread().interrupt();throw interrupted;
        } catch(ExecutionException failure) {
            cancelled.set(true);response.cancel(true);cancel(subscriber);
            if(failure.getCause() instanceof com.example.supportbot.service.AttachmentService.MediaSizeException size)throw size;
            if(failure.getCause() instanceof MediaHttpStatusException status)throw status;
            throw new IOException("MAX scoped media download failed");
        } catch(TimeoutException|CancellationException failure) {
            cancelled.set(true);response.cancel(true);cancel(subscriber);
            // CDN URLs can contain credentials: neither the URL nor transport exception becomes persisted/logged metadata.
            throw new java.net.SocketTimeoutException("MAX scoped media download timed out");
        }
    }
    private static void cancel(AtomicReference<LimitedBody> ref) {var body=ref.get();if(body!=null)body.cancel();}
    private static final class MediaHttpStatusException extends IOException {
        MediaHttpStatusException(int status) {super("MAX media download HTTP "+status);}
    }

    static final class LimitedBody implements HttpResponse.BodySubscriber<MaxApiClient.DownloadedQuestionnaireAttachment> {
        private final CompletableFuture<MaxApiClient.DownloadedQuestionnaireAttachment> result=new CompletableFuture<>();
        private java.nio.file.Path file;
        private OutputStream output;
        private long count;
        private MaxApiClient.DownloadedQuestionnaireAttachment completed;
        private Flow.Subscription subscription;
        private long expected=-1;
        private String contentType;
        private boolean done;
        LimitedBody(HttpResponse.ResponseInfo info) {
            try {
                if(info.statusCode()!=200){failStatus(info.statusCode());return;}
                var lengths=info.headers().allValues("Content-Length");
                if(lengths.size()>1)throw new IOException("Ambiguous MAX scoped media length");
                if(!lengths.isEmpty()) {
                    if(!lengths.get(0).matches("[0-9]{1,19}"))throw new IOException("Invalid MAX scoped media length");
                    expected=Long.parseLong(lengths.get(0));
                    if(expected<1){failSize();return;}
                }
                contentType=info.headers().firstValue("Content-Type").orElse(null);
                if(contentType!=null && contentType.length()>255)throw new IOException("Invalid MAX scoped media type");
            } catch(Exception invalid) {fail();}
        }
        @Override public CompletionStage<MaxApiClient.DownloadedQuestionnaireAttachment> getBody(){return result;}
        @Override public synchronized void onSubscribe(Flow.Subscription value) {
            if(done || subscription!=null){value.cancel();return;}
            subscription=value;
            try {file=java.nio.file.Files.createTempFile("iguana-max-media-",".bin");output=java.nio.file.Files.newOutputStream(file);}
            catch(IOException failure){fail();return;}
            value.request(1);
        }
        @Override public synchronized void onNext(List<ByteBuffer> chunks) {
            if(done)return;
            try {
                for(var chunk:chunks) {
                    if(expected>=0 && chunk.remaining()>expected-count){fail();return;}
                    byte[] buffer=new byte[Math.min(8192,chunk.remaining())];
                    while(chunk.hasRemaining()){int n=Math.min(buffer.length,chunk.remaining());chunk.get(buffer,0,n);output.write(buffer,0,n);count+=n;}
                }
            }catch(IOException failure){fail();return;}
            if(subscription!=null)subscription.request(1);
        }
        @Override public synchronized void onError(Throwable failure){fail();}
        @Override public synchronized void onComplete() {
            if(done)return;
            if(count==0){failSize();return;}
            if(expected>=0 && expected!=count){fail();return;}
            try {output.close();output=null;}
            catch(IOException failure){fail();return;}
            done=true;completed=MaxApiClient.DownloadedQuestionnaireAttachment.fromFile(file,count,contentType);
            if(!result.complete(completed))cleanup();
        }
        synchronized void cancel(){if(done){cleanup();return;}fail();}
        private void cleanup() {
            try {if(output!=null)output.close();}catch(IOException ignored){}
            output=null;
            try {if(file!=null)java.nio.file.Files.deleteIfExists(file);}catch(IOException ignored){}
        }
        private void failSize(){finish(new com.example.supportbot.service.AttachmentService.MediaSizeException());}
        private void failStatus(int status){finish(new MediaHttpStatusException(status));}
        private void fail(){finish(new IOException("Invalid or unavailable MAX scoped media bytes"));}
        private void finish(IOException failure) {
            if(done)return;done=true;cleanup();result.completeExceptionally(failure);
            if(subscription!=null)subscription.cancel();
        }
    }
}
