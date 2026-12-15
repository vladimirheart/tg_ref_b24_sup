package com.example.supportbot.service;
/** Monotonic update duration without message bodies, identities or credentials. */
public final class BotStageTimer implements AutoCloseable {
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(BotStageTimer.class);
 private final String platform;
 private final long started=System.nanoTime();
 private BotStageTimer(String platform){this.platform=platform;}
 public static BotStageTimer update(String platform){return new BotStageTimer(platform);}
 public void close(){LOG.info("bot_stage stage=update platform={} elapsed_ms={}",platform,(System.nanoTime()-started)/1_000_000);}
 public static java.net.http.HttpResponse<String> send(String stage,java.net.http.HttpClient client,java.net.http.HttpRequest request)throws java.io.IOException,InterruptedException{
  long start=System.nanoTime();int status=0;
  try{var response=client.send(request,java.net.http.HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));status=response.statusCode();return response;}
  finally{LOG.info("bot_stage stage={} status={} elapsed_ms={}",stage,status,(System.nanoTime()-start)/1_000_000);}
 }
}
