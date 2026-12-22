"""Full source build and mandatory release proof. No deployment, migration or Git mutation."""
import argparse,hashlib,json,os,shutil,subprocess,sys,uuid,xml.etree.ElementTree as ET
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/'.release/verified'
MODULES=['spring-panel','java-bot/bot-core','java-bot/bot-telegram','java-bot/bot-vk','java-bot/bot-max']
CRITICAL=['com.example.panel.service.RuntimeLeaseRedisTest','com.example.panel.service.BackendOpsClaimLossPostgresTest','com.example.panel.service.RegistrationNoticePostgresTest','com.example.panel.service.ClientTicketReceiptPostgresTest','com.example.panel.config.JdbcPoolReleasePostgresTest','com.example.panel.service.DialogAutoCloseTransactionPostgresTest','com.example.panel.service.SharedWorkMainHttpPostgresTest','com.example.supportbot.service.RegistrationNoticeClientTest','com.example.supportbot.service.RegistrationNoticePublisherTest']
def run(args,cwd=ROOT,env=None):subprocess.run([str(x) for x in args],cwd=cwd,env=env,check=True)
def capture(*args):return subprocess.check_output(args,cwd=ROOT).decode('utf-8').strip()
def sha(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def maven(project,args,repo):
 wrapper=ROOT/project/('mvnw.cmd' if os.name=='nt' else 'mvnw');cmd=[wrapper] if os.name=='nt' else ['bash',wrapper]
 env={k:v for k,v in os.environ.items() if not k.startswith(('APP_','SPRING_','MONITORING_','FEEDBACK_CHAIN_')) and k!='SHARED_CONFIG_DIR'}
 env['MAVEN_OPTS']='-Xmx512m';env['JDK_JAVA_OPTIONS']='-Xmx768m -Dspring.test.context.cache.maxSize=4 -Dfile.encoding=UTF-8'
 run([*cmd,'-B',*(('-Dmaven.repo.local='+str(Path(repo).resolve()),) if repo else ()),*args],ROOT/project,env)
def inputs():
 names=capture('git','-c','core.quotepath=false','ls-files','--cached','--others','--exclude-standard').splitlines()
 return sorted({n for n in names if (n.startswith(('spring-panel/src/','spring-panel/.mvn/','java-bot/','docker/','tools/','scripts/','.github/')) or n in ['spring-panel/pom.xml','spring-panel/mvnw','spring-panel/mvnw.cmd','.dockerignore','.gitignore']) and not any(x in n.split('/') for x in ['target','.m2','node_modules','__pycache__']) and not n.endswith(('.log','.db')) and (ROOT/n).is_file()})
def main():
 global OUT
 p=argparse.ArgumentParser();p.add_argument('mode',choices=['build','verify','image']);p.add_argument('--maven-repository',default='');p.add_argument('--allow-dirty',action='store_true');args=p.parse_args()
 if args.mode in ['verify','image']:
  run(['java',ROOT/'tools/ReleaseProofVerifier.java',OUT]);props=dict(line.split('=',1) for line in (OUT/'manifest.properties').read_text().splitlines() if '=' in line)
  for line in (OUT/'files.sha256').read_text().splitlines():
   digest,name=line.split('\t',1)
   if name.startswith('source/'):assert sha(ROOT/name[7:])==digest,'Source differs from tested bundle: '+name
  if args.mode=='verify':return
  bundle=hashlib.sha256(''.join(props['jar.'+name+'.sha256'] for name in ['panel','bot-telegram','bot-vk','bot-max']).encode('ascii')).hexdigest()[:12]
  run(['docker','build','--pull=false','-f','docker/panel.Dockerfile','-t','iguana-panel:verified-'+props['source.commit'][:12]+'-'+bundle,'.']);return
 dirty=bool(capture('git','status','--porcelain','--untracked-files=all'))
 if not args.allow_dirty and dirty:raise SystemExit('Release requires a clean exact commit. Use --allow-dirty only for an explicitly reviewed isolated candidate.')
 if OUT.exists():raise SystemExit('Verified bundle already exists; choose a fresh isolated checkout. No old proof will be overwritten.')
 final=OUT;OUT=ROOT/'.release'/('verified-build-'+uuid.uuid4().hex)
 commit=capture('git','rev-parse','HEAD');stamp=capture('git','show','-s','--format=%cI','HEAD');timestamp='-Dproject.build.outputTimestamp='+stamp
 run([sys.executable,'-m','unittest','discover','-s','tools','-p','test_verified_release.py'])
 run([sys.executable,'-m','unittest','discover','-s','tools','-p','test_audit_soak.py'])
 run([sys.executable,ROOT/'tools/audit-fixture-images.py'])
 before={n:sha(ROOT/n) for n in inputs()}
 # Packaging runs tests; Docker never repeats an unchecked compilation with another toolchain.
 maven('spring-panel',['clean','verify',timestamp],args.maven_repository)
 maven('java-bot',['clean','verify',timestamp],args.maven_repository)
 js=sorted((ROOT/'spring-panel/src/test/js').glob('*.test.js'));run(['node','--test',*js]);run(['node',ROOT/'tools/audit-regression-377.cjs'])
 run([sys.executable,ROOT/'tools/check-project-docs.py'])
 run(['node',ROOT/'tools/audit-377-browser-qa.cjs'])
 run([sys.executable,ROOT/'tools/audit-load-380.py','--duration-seconds','120'])
 shell='powershell' if os.name=='nt' else 'pwsh';run([shell,'-NoProfile','-File',ROOT/'tools/nginx-telemetry-377-qa.ps1'])
 after={n:sha(ROOT/n) for n in inputs()}
 # Sass may reproduce generated resources; all other source must remain the tested snapshot.
 drift={n for n in set(before)|set(after) if before.get(n)!=after.get(n)}
 if any(not n.startswith('spring-panel/src/main/resources/static/css/') for n in drift):raise SystemExit('Source changed during validation: '+str(sorted(drift)))
 OUT.mkdir(parents=True,exist_ok=False);reports=[];total=skipped=0;good=set()
 for module in MODULES:
  module_reports=list((ROOT/module/'target/surefire-reports').glob('TEST-*.xml'))
  if not module_reports:raise RuntimeError('No executed tests in '+module)
  for report in module_reports:
   suite=ET.parse(report).getroot();assert int(suite.get('failures',0))==int(suite.get('errors',0))==0,report
   total+=int(suite.get('tests',0));skipped+=int(suite.get('skipped',0))
   if int(suite.get('tests',0))>0 and int(suite.get('skipped',0))==0:good.add(suite.get('name'))
   target=OUT/'reports'/Path(module).name/report.name;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(report,target)
 assert set(CRITICAL)<=good,'Missing or skipped critical regressions: '+str(set(CRITICAL)-good)
 for name in ['audit-load-380.json','audit-377-browser.json']:
  report=ROOT/'spring-panel/target'/name;assert report.is_file(),report
  if name=='audit-load-380.json':
   gate=json.loads(report.read_text(encoding='utf-8'));assert gate['status']=='GREEN' and gate['operators']==10 and gate['duration_seconds']>=120 and gate['production_controls_unchanged'] and gate['provider_stub_only']
  target=OUT/'gates'/name;target.parent.mkdir(exist_ok=True);shutil.copy2(report,target)
 for n in after:
  target=OUT/'source'/n;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(ROOT/n,target)
 snapshot=hashlib.sha256(''.join(after[n]+'\t'+n+'\n' for n in sorted(after)).encode('utf-8')).hexdigest()
 props={'format':'1','source.commit':commit,'source.dirty':str(dirty).lower(),'source.snapshot.sha256':snapshot,'source.timestamp':stamp,'tests.green':'true','tests.total':str(total),'tests.skipped':str(skipped),'tests.critical':','.join(CRITICAL),'gate.browser':'true','gate.mixed-load':'true','load.operators':'10'}
 for name,module in [('panel','spring-panel'),('bot-telegram','java-bot/bot-telegram'),('bot-vk','java-bot/bot-vk'),('bot-max','java-bot/bot-max')]:
  jars=[x for x in (ROOT/module/'target').glob(name+'-*.jar') if not x.name.endswith(('-sources.jar','-javadoc.jar'))];assert len(jars)==1,(name,jars)
  target=OUT/'artifacts'/(name+'.jar');target.parent.mkdir(exist_ok=True);shutil.copy2(jars[0],target);props['jar.'+name+'.sha256']=sha(target)
 # A second cold compilation from exactly the tested snapshot proves application artifact reproducibility.
 repro=ROOT/'.release'/('repro-'+uuid.uuid4().hex);repro.mkdir(parents=True,exist_ok=False)
 for n in after:
  target=repro/n;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(ROOT/n,target)
 maven(repro/'spring-panel',['clean','package','-DskipTests',timestamp],args.maven_repository)
 maven(repro/'java-bot',['clean','package','-DskipTests',timestamp],args.maven_repository)
 for name,module in [('panel','spring-panel'),('bot-telegram','java-bot/bot-telegram'),('bot-vk','java-bot/bot-vk'),('bot-max','java-bot/bot-max')]:
  jars=list((repro/module/'target').glob(name+'-*.jar'));assert len(jars)==1 and sha(jars[0])==props['jar.'+name+'.sha256'],'Cold-build JAR mismatch: '+name
 props['tests.reproducible']='true'
 # The generated second checkout contains only this run's copied source/targets.
 assert repro.resolve().parent==(ROOT/'.release').resolve() and repro.name.startswith('repro-');shutil.rmtree(repro)
 (OUT/'manifest.properties').write_text(''.join(k+'='+v+'\n' for k,v in props.items()),encoding='utf-8')
 (OUT/'files.sha256').write_text(''.join(sha(x)+'\t'+x.relative_to(OUT).as_posix()+'\n' for x in sorted(OUT.rglob('*')) if x.is_file() and x.name not in ['manifest.properties','files.sha256']),encoding='utf-8')
 run(['java',ROOT/'tools/ReleaseProofVerifier.java',OUT])
 (OUT/'summary.json').write_text(json.dumps(props,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
 OUT.rename(final);OUT=final
 print('Full verified bundle:',OUT,'; no deployment or Git mutation')
if __name__=='__main__':main()
