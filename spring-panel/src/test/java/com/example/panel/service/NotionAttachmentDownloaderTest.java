package com.example.panel.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotionAttachmentDownloaderTest {
    @TempDir Path temp;
    @Test void refusesInternalAndUntrustedLinksBeforeAnyRequest() {
        for (String url : new String[]{"http://127.0.0.1/manual.pdf", "https://localhost/a.pdf",
                "https://169.254.169.254/a.pdf", "https://notion.so.attacker.test/a.pdf",
                "https://user:password@notion.so/a.pdf", "https://notion.so:8443/a.pdf"})
            assertThatThrownBy(()->NotionAttachmentDownloader.validate(URI.create(url))).isInstanceOf(java.io.IOException.class);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void downloadsMoreThan25MiBWithAndWithoutContentLength(boolean declaredLength) throws Exception {
        long length=26L*1024*1024;
        var source=new GeneratedStream(length,false);
        var http=mock(HttpClient.class);
        var headers=HttpHeaders.of(declaredLength?Map.of("Content-Length",List.of(Long.toString(length))):Map.of(),(k,v)->true);
        stubResponse(http,source,headers);
        URI uri=URI.create("https://files.notion.so/book.pdf");
        try(var download=trustedDownloader(http,uri).download(uri.toString())) {
            assertThat(source.closed).isTrue();
            assertThat(download.body().transferTo(OutputStream.nullOutputStream())).isEqualTo(length);
        }
        try(var files=Files.list(temp)){assertThat(files).isEmpty();}
    }

    @Test void closesFailedDownloadAndLeavesNoTemporaryFile() throws Exception {
        Path existing=temp.resolve("existing.bin");Files.writeString(existing,"existing");
        var source=new GeneratedStream(1024,true);var http=mock(HttpClient.class);
        stubResponse(http,source,HttpHeaders.of(Map.of(),(k,v)->true));
        URI uri=URI.create("https://files.notion.so/book.pdf");
        assertThatThrownBy(()->trustedDownloader(http,uri).download(uri.toString()))
                .isInstanceOf(IOException.class).hasMessageContaining("broken source");
        assertThat(source.closed).isTrue();assertThat(Files.readString(existing)).isEqualTo("existing");
        try(var files=Files.list(temp)){assertThat(files).containsExactly(existing);}
    }

    private NotionAttachmentDownloader trustedDownloader(HttpClient http,URI expected) {
        return new NotionAttachmentDownloader(http,temp) {
            @Override void validateTarget(URI uri){assertThat(uri).isEqualTo(expected);}
        };
    }

    @SuppressWarnings({"unchecked","rawtypes"})
    private void stubResponse(HttpClient http,InputStream body,HttpHeaders headers) throws Exception {
        HttpResponse<InputStream> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);when(response.headers()).thenReturn(headers);when(response.body()).thenReturn(body);
        when(http.send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class))).thenReturn((HttpResponse)response);
    }

    private static class GeneratedStream extends InputStream {
        long remaining;final boolean broken;boolean closed;boolean emitted;
        GeneratedStream(long length,boolean broken){this.remaining=length;this.broken=broken;}
        @Override public int read(){throw new AssertionError("Use bounded bulk reads");}
        @Override public int read(byte[] buffer,int offset,int length) throws IOException {
            if(broken && emitted)throw new IOException("broken source");
            if(remaining==0)return -1;int count=(int)Math.min(remaining,length);
            Arrays.fill(buffer,offset,offset+count,(byte)7);remaining-=count;emitted=true;return count;
        }
        @Override public byte[] readAllBytes(){throw new AssertionError("Do not buffer entire attachments in memory");}
        @Override public void close(){closed=true;}
    }
}
