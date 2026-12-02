package com.example.panel.storage;

import java.io.*;
import java.nio.file.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.security.*;
import java.util.*;
import org.springframework.core.io.InputStreamResource;

/** Read proof uses frozen canonical ticket fields, never today's bindings or catalog. */
public final class QuestionnaireMediaStorageProof {
    private QuestionnaireMediaStorageProof() { }
    public static boolean isScoped(String key) {
        if(key==null) return false;
        String normalized=key.strip().replace('\\','/').replaceFirst("^/+","").toLowerCase(Locale.ROOT);
        return normalized.startsWith("questionnaires/telegram/") || normalized.startsWith("questionnaires/vk/")
            || normalized.startsWith("questionnaires/max/");
    }
    public static boolean matches(ResultSet row,String key) throws SQLException {
        Long channel=(Long)row.getObject("proof_channel"),user=(Long)row.getObject("proof_user"),business=(Long)row.getObject("proof_business"),provider=(Long)row.getObject("proof_provider");
        String catalog=row.getString("proof_catalog"),sha=row.getString("content_hash");Long size=(Long)row.getObject("size");
        String platform=row.getString("proof_platform");boolean batch="vk".equals(platform)||"max".equals(platform);
        if(!"USER_SELECTION".equals(row.getString("proof_source")) || (!"telegram".equals(platform) && !batch)
                || channel==null || channel<=0 || user==null || user<=0 || provider==null || provider<=0 || (business!=null && business<=0)
                || !Objects.equals(channel,row.getObject("proof_history_channel")) || !Objects.equals(channel,row.getObject("proof_metadata_channel"))
                || catalog==null || !catalog.matches("[a-f0-9]{64}") || sha==null || !sha.matches("[a-f0-9]{64}")
                || size==null || size<1) return false;
        String prefix="questionnaires/"+platform+"/"+channel+"/"+(business==null?"general":"business-"+business)+"/"+user+"/"+catalog+"/"+provider+"/";
        return key!=null && key.startsWith(prefix) && key.substring(prefix.length()).matches((batch?"(?:[1-9]|10)/":"")+sha+"\\.[a-z0-9]{1,10}");
    }
    private static void require(AttachmentObjectStorageService.StoredBinary binary,String hash,Long size)throws IOException {
        if(hash==null || !hash.matches("[a-f0-9]{64}") || size==null || size<1 || binary.size()!=size)throw new IOException("Invalid media size/hash");
    }
    private static long copy(AttachmentObjectStorageService.StoredBinary binary,String hash,Long size,OutputStream output)throws IOException {
        require(binary,hash,size);
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            var input=new DigestInputStream(binary.inputStream(),digest);
            long count=0;byte[] buffer=new byte[8192];int read;
            while((read=input.read(buffer))!=-1) {
                if(read>size-count)throw new IOException("Media bytes changed");
                output.write(buffer,0,read);count+=read;
            }
            if(count!=size || !hash.equals(HexFormat.of().formatHex(digest.digest())))throw new IOException("Media bytes changed");
            return count;
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    public static long verify(AttachmentObjectStorageService.StoredBinary binary,String hash,Long size)throws IOException {
        return copy(binary,hash,size,OutputStream.nullOutputStream());
    }
    /** Verify before disclosing bytes; then stream a private snapshot and delete it on close. */
    public static VerifiedDownload prepare(AttachmentObjectStorageService.StoredBinary binary,String hash,Long size)throws IOException {
        require(binary,hash,size);
        Path file=Files.createTempFile("iguana-verified-media-",".bin");
        try {
            try(var output=Files.newOutputStream(file)){copy(binary,hash,size,output);}
            var input=Files.newInputStream(file,StandardOpenOption.DELETE_ON_CLOSE);
            return new VerifiedDownload(new InputStreamResource(input),size,input);
        }catch(IOException|RuntimeException failure){Files.deleteIfExists(file);throw failure;}
    }
    public record VerifiedDownload(InputStreamResource resource,long size,InputStream input) implements AutoCloseable {
        @Override public void close()throws IOException{input.close();}
    }
}
