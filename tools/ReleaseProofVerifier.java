import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import javax.xml.parsers.DocumentBuilderFactory;

/** No dependencies or network. A runtime image contains exactly the tested full artifacts. */
public class ReleaseProofVerifier {
 static String sha(Path p)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p)));}
 static void require(boolean valid,String message){if(!valid)throw new IllegalStateException(message);}
 public static void main(String[] args)throws Exception{
  Path root=Path.of(args[0]).toAbsolutePath().normalize();Properties proof=new Properties();
  try(var reader=Files.newBufferedReader(root.resolve("manifest.properties"),StandardCharsets.UTF_8)){proof.load(reader);}
  require("1".equals(proof.getProperty("format"))&&"true".equals(proof.getProperty("tests.green")),"Missing successful test proof");
  require(proof.getProperty("source.commit","").matches("[0-9a-f]{40}"),"Missing exact commit");
  require(Integer.parseInt(proof.getProperty("tests.total","0"))>0,"No tests executed");
  require("true".equals(proof.getProperty("tests.reproducible")),"Cold-build artifact identity was not proved");
  require("true".equals(proof.getProperty("gate.browser"))&&"true".equals(proof.getProperty("gate.mixed-load"))
    &&"10".equals(proof.getProperty("load.operators")),"Browser/mixed-load gate is missing");
  require(Files.isRegularFile(root.resolve("gates/audit-load-380.json"))&&Files.isRegularFile(root.resolve("gates/audit-377-browser.json")),"Gate evidence is missing");
  var factory=DocumentBuilderFactory.newInstance();factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
  Set<String> suites=new HashSet<>(),declared=new HashSet<>();int tests=0;
  for(String line:Files.readAllLines(root.resolve("files.sha256"),StandardCharsets.UTF_8)){
   if(line.isBlank())continue;String[] entry=line.split("\t",2);require(entry.length==2&&entry[0].matches("[a-f0-9]{64}"),"Invalid file manifest");
   require(declared.add(entry[1]),"Duplicate proof path");
   Path file=root.resolve(entry[1]).normalize();require(file.startsWith(root)&&Files.isRegularFile(file)&&!Files.isSymbolicLink(file),"Unsafe or missing proof path");
   require(sha(file).equals(entry[0]),"Artifact/source/report drift: "+entry[1]);
   if(entry[1].startsWith("reports/")&&entry[1].endsWith(".xml")){
    var suite=factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement();
    require("testsuite".equals(suite.getTagName()),"Not a JUnit suite");
    require(Integer.parseInt(suite.getAttribute("failures"))==0&&Integer.parseInt(suite.getAttribute("errors"))==0,"Failed JUnit suite");
    int count=Integer.parseInt(suite.getAttribute("tests"));tests+=count;
    if(count>0&&Integer.parseInt(suite.getAttribute("skipped"))==0)suites.add(suite.getAttribute("name"));
   }
  }
  Set<String> actual=new HashSet<>();
  try(var paths=Files.walk(root)){
   paths.forEach(file->{require(!Files.isSymbolicLink(file),"Symlinks are not release inputs");if(Files.isRegularFile(file)){
    String name=root.relativize(file).toString().replace('\\','/');
    if(!List.of("manifest.properties","files.sha256","summary.json").contains(name))actual.add(name);
   }});
  }
  require(actual.equals(declared),"Unlisted or missing release files");
  require(tests==Integer.parseInt(proof.getProperty("tests.total")),"Test total mismatch");
  for(String critical:List.of("com.example.panel.service.RuntimeLeaseRedisTest","com.example.panel.service.BackendOpsClaimLossPostgresTest","com.example.panel.service.RegistrationNoticePostgresTest",
    "com.example.panel.service.ClientTicketReceiptPostgresTest","com.example.panel.config.JdbcPoolReleasePostgresTest",
    "com.example.panel.service.DialogAutoCloseTransactionPostgresTest","com.example.panel.service.SharedWorkMainHttpPostgresTest",
    "com.example.supportbot.service.RegistrationNoticeClientTest","com.example.supportbot.service.RegistrationNoticePublisherTest"))
   require(suites.contains(critical),"Required regression is missing/skipped: "+critical);
  for(String critical:proof.getProperty("tests.critical","").split(","))require(!critical.isBlank()&&suites.contains(critical),"Critical suite missing or skipped: "+critical);
  for(String name:List.of("panel","bot-telegram","bot-vk","bot-max")){
   Path jar=root.resolve("artifacts/"+name+".jar");require(sha(jar).equals(proof.getProperty("jar."+name+".sha256")),"JAR differs from tested package: "+name);
   try(var archive=new JarFile(jar.toFile())){
    require(archive.getManifest()!=null,"Missing manifest: "+name);
    var attrs=archive.getManifest().getMainAttributes();String start=attrs.getValue("Start-Class");
    require("org.springframework.boot.loader.launch.JarLauncher".equals(attrs.getValue("Main-Class"))&&start!=null,
      "Not a full executable JAR: "+name);
    require(archive.getJarEntry("org/springframework/boot/loader/launch/JarLauncher.class")!=null
      &&archive.getJarEntry("BOOT-INF/classes/"+start.replace('.','/')+".class")!=null
      &&archive.stream().anyMatch(entry->entry.getName().startsWith("BOOT-INF/lib/")&&entry.getName().endsWith(".jar")),"Thin or incomplete runtime JAR: "+name);
   }
  }
  System.out.println("Verified exact full artifacts, source snapshot and "+tests+" Java tests at "+proof.getProperty("source.commit"));
 }
}
