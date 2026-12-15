package com.example.panel.service;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Service;
/** Bounded tags only: stages, platforms and outcomes; never tickets, users, tokens or message content. */
@Service
public class RuntimeStageMetrics {
 private final MeterRegistry meters;
 public RuntimeStageMetrics(MeterRegistry meters){this.meters=meters;}
 public void record(String stage,String platform,String outcome,Duration elapsed){
  platform=java.util.Set.of("telegram","vk","max").contains(java.util.Objects.toString(platform,""))?platform:"unknown";
  Timer.builder("iguana.bot.pipeline.duration").tags("stage",stage,"platform",platform,"outcome",outcome)
   .publishPercentileHistogram().register(meters).record(elapsed.isNegative()?Duration.ZERO:elapsed);
 }
}
