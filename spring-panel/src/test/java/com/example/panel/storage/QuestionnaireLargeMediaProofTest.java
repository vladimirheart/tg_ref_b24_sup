package com.example.panel.storage;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;
class QuestionnaireLargeMediaProofTest {
    @TempDir Path temp;
    @Test void largeMediaIsVerifiedBeforeStreamingWithoutAnApplicationByteCap()throws Exception {
        Path file=temp.resolve("large.bin");long size=61L*1024*1024;
        try(var bytes=new RandomAccessFile(file.toFile(),"rw")){bytes.setLength(size);}
        var hash=MessageDigest.getInstance("SHA-256");
        try(var input=new DigestInputStream(Files.newInputStream(file),hash)){input.transferTo(OutputStream.nullOutputStream());}
        String sha=HexFormat.of().formatHex(hash.digest());
        try(var binary=new AttachmentObjectStorageService.StoredBinary("fixture","application/octet-stream",size,Files.newInputStream(file))){
            assertThat(QuestionnaireMediaStorageProof.verify(binary,sha,size)).isEqualTo(size);
        }
        try(var binary=new AttachmentObjectStorageService.StoredBinary("fixture","application/octet-stream",size,Files.newInputStream(file));
            var download=QuestionnaireMediaStorageProof.prepare(binary,sha,size)){
            assertThat(download.size()).isEqualTo(size);
            assertThat(download.resource().getInputStream().transferTo(OutputStream.nullOutputStream())).isEqualTo(size);
        }
    }
    @Test void wrongHashAndDeclaredLengthStillRejectBeforeDisclosingBytes() {
        for(int variant=0;variant<2;variant++){
            byte[] data={1,2,3};String sha;
            try{sha=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));}catch(Exception e){throw new AssertionError(e);}
            var binary=new AttachmentObjectStorageService.StoredBinary("fixture","application/octet-stream",3,new ByteArrayInputStream(data));
            String expected=variant==0?"a".repeat(64):sha;long size=variant==0?3:2;
            assertThatThrownBy(()->QuestionnaireMediaStorageProof.prepare(binary,expected,size)).isInstanceOf(IOException.class);
        }
    }
}
