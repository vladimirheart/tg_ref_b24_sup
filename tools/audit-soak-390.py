"""Opt-in 30 minute mixed soak with three real, scoped bot JVMs; never a production endpoint."""
import argparse,ctypes,hashlib,importlib.util,json,os,re,signal,subprocess,threading,time,urllib.parse
from pathlib import Path

spec=importlib.util.spec_from_file_location('audit_load',Path(__file__).with_name('audit-load-380.py'))
base=importlib.util.module_from_spec(spec);spec.loader.exec_module(base)


class SdkProvider(base.Provider):
 def __init__(self,folder):
  self.native={};self.updates={};self.messages=[];self.calls={};self.next_update=100000;self.condition=threading.Condition()
  super().__init__(folder)
 def register(self,token,platform):
  with self.condition:self.native[token]=platform;self.updates[token]=[]
 def incoming(self,token,user,text):
  with self.condition:
   self.next_update+=1;n=self.next_update
   if self.native[token]=='telegram':
    update={'update_id':n,'message':{'message_id':n,'date':int(time.time()),'chat':{'id':user,'type':'private','first_name':'Soak'},'from':{'id':user,'is_bot':False,'first_name':'Soak','username':'soak_guest'},'text':text}}
   else:
    update={'update_type':'message_created','update_id':str(n),'timestamp':int(time.time()*1000),'message':{'sender':{'user_id':user,'name':'Soak guest','username':'soak_guest'},'recipient':{'chat_id':user,'chat_type':'dialog'},'timestamp':int(time.time()*1000),'body':{'mid':str(n),'text':text}}}
   self.updates[token].append((n,update));self.condition.notify_all()
 def response_payload(self,path,body,headers,seq):
  parsed=urllib.parse.urlsplit(path);query=urllib.parse.parse_qs(parsed.query)
  match=re.match(r'/bot([^/]+)/([^/]+)',parsed.path)
  token=match.group(1) if match else headers.get('Authorization','');method=(match.group(2) if match else parsed.path).lower()
  if token not in self.native:return super().response_payload(path,body,headers,seq)
  try:data=json.loads(body) if body else {}
  except ValueError:data={k:v[0] for k,v in urllib.parse.parse_qs(body.decode()).items()}
  def param(name,default=''):return data.get(name,query.get(name,[default])[0])
  platform=self.native[token]
  with self.condition:
   key=platform+':'+method;self.calls[key]=self.calls.get(key,0)+1
  if method in ['getupdates','/updates']:
   offset=int(param('offset','0') or 0) if platform=='telegram' else int(param('marker','0') or 0)
   with self.condition:
    self.updates[token]=[(n,u) for n,u in self.updates[token] if n>=offset] if platform=='telegram' else [(n,u) for n,u in self.updates[token] if n>offset]
    if not self.updates[token] and int(param('timeout','25') or 0)>0:self.condition.wait(1)
    batch=list(self.updates[token]);updates=[u for n,u in batch]
   return {'ok':True,'result':updates} if platform=='telegram' else {'updates':updates,'marker':str(batch[-1][0] if batch else offset)}
  if method in ['sendmessage','/messages']:
   user=int(param('chat_id','0')) if platform=='telegram' else int(param('user_id',param('chat_id','0')));text=str(param('text'))
   with self.condition:self.messages.append({'token':token,'user':user,'text':text,'time':time.monotonic()})
   # One free-text question, followed by canonical registration. No real user exists.
   if text.splitlines() and text.splitlines()[0] in ['Fixture question','Global fixture']:self.incoming(token,user,'Soak questionnaire answer')
   def buttons(value):
    if isinstance(value,str):
     if re.fullmatch(r'(?:1\. [^\n]+|[^\n]+ \[[a-f0-9]{12}:[1-9][0-9]*\])',value):yield value
     elif value.startswith(('{','[')):
      try:yield from buttons(json.loads(value))
      except ValueError:pass
    elif isinstance(value,dict):
     for nested in value.values():yield from buttons(nested)
    elif isinstance(value,list):
     for nested in value:yield from buttons(nested)
   option=next(buttons(data),None)
   if option:self.incoming(token,user,option)
   if platform=='max':return {'success':True,'message':{'recipient':{'user_id':user},'body':{'mid':str(seq)},'timestamp':int(time.time()*1000)}}
   return {'ok':True,'result':{'message_id':seq,'date':int(time.time()),'chat':{'id':user,'type':'private'},'text':text}}
  if method=='getme':return {'ok':True,'result':{'id':123456,'is_bot':True,'first_name':'Soak','username':'soak_fixture_bot'}}
  if method=='getuserprofilephotos':return {'ok':True,'result':{'total_count':0,'photos':[]}}
  if method.startswith('/chats/'):return {'chat_id':int(parsed.path.rsplit('/',1)[1]),'type':'dialog','participants_count':2}
  return {'ok':True,'result':True}


def process_memory(pid):
 """OS resident/private bytes of this fixture's recorded process, without a psutil dependency."""
 if os.name!='nt':
  status=Path('/proc',str(pid),'status').read_text();rss=int(re.search(r'^VmRSS:\s+(\d+)',status,re.M)[1])*1024
  fields=Path('/proc',str(pid),'stat').read_text().rsplit(')',1)[1].split()
  return {'rss_bytes':rss,'cpu_seconds':(int(fields[11])+int(fields[12]))/os.sysconf('SC_CLK_TCK')}
 class Counters(ctypes.Structure):
  _fields_=[('cb',ctypes.c_ulong),('PageFaultCount',ctypes.c_ulong)]+[(n,ctypes.c_size_t) for n in ['PeakWorkingSetSize','WorkingSetSize','QuotaPeakPagedPoolUsage','QuotaPagedPoolUsage','QuotaPeakNonPagedPoolUsage','QuotaNonPagedPoolUsage','PagefileUsage','PeakPagefileUsage','PrivateUsage']]
 kernel=ctypes.WinDLL('kernel32',use_last_error=True);psapi=ctypes.WinDLL('psapi',use_last_error=True)
 kernel.OpenProcess.restype=ctypes.c_void_p;kernel.CloseHandle.argtypes=[ctypes.c_void_p]
 psapi.GetProcessMemoryInfo.argtypes=[ctypes.c_void_p,ctypes.POINTER(Counters),ctypes.c_ulong]
 handle=kernel.OpenProcess(0x410,False,pid);assert handle,'Cannot inspect own child PID'
 try:
  value=Counters();value.cb=ctypes.sizeof(value);assert psapi.GetProcessMemoryInfo(handle,ctypes.byref(value),value.cb)
  stamps=[ctypes.c_ulonglong() for _ in range(4)]
  kernel.GetProcessTimes.argtypes=[ctypes.c_void_p]+[ctypes.POINTER(ctypes.c_ulonglong)]*4
  assert kernel.GetProcessTimes(handle,*(ctypes.byref(v) for v in stamps))
  return {'rss_bytes':value.WorkingSetSize,'private_bytes':value.PrivateUsage,'cpu_seconds':(stamps[2].value+stamps[3].value)/10000000}
 finally:kernel.CloseHandle(handle)


def available_memory():
 if os.name!='nt':return int(re.search(r'^MemAvailable:\s+(\d+)',Path('/proc/meminfo').read_text(),re.M)[1])*1024
 class Status(ctypes.Structure):
  _fields_=[('length',ctypes.c_ulong),('load',ctypes.c_ulong)]+[(n,ctypes.c_ulonglong) for n in ['total','available','page_total','page_available','virtual_total','virtual_available','extended']]
 status=Status();status.length=ctypes.sizeof(status);assert ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status))
 return status.available


class SoakFixture(base.Fixture):
 def __init__(self,jar_directory=None):
  super().__init__();self.jar_directory=jar_directory;self.native=[];self.native_users=[];self.native_stop=threading.Event();self.native_thread=None;self.native_errors=[];self.latencies={};self.latency_lock=threading.Lock();self.started=None
  nonce=os.environ.get('AUDIT_SOAK_CONTROLLER_NONCE')
  if nonce:
   assert re.fullmatch('[a-f0-9]{32}',nonce),'Invalid fixture controller nonce'
   own=json.loads(base.run(['docker','inspect',os.environ['HOSTNAME']]))[0]
   assert own['Config']['Labels'].get('io.iguana.audit390-controller')==nonce and own['HostConfig']['NetworkMode']=='none','Only an owned, network-isolated controller may share its loopback namespace'
   self.container_network_id=own['Id']
   (self.folder/'controller-owner.json').write_text(json.dumps({'controller_id':own['Id'],'controller_nonce':nonce,'fixture_nonce':self.nonce}),encoding='utf-8')
 def create_provider(self):return SdkProvider(self.folder)
 def heap_limit_mb(self,role):return 384
 def jvm_options(self,role):return ['-Xms64m','-XX:ActiveProcessorCount=2']
 def configure_runtime(self):
  self.common['APP_BOTS_INFRASTRUCTURE_RABBITMQ_MANAGEMENT_URL']='http://127.0.0.1:'+str(self.rabbit_http)
 def record_latency(self,stage,elapsed):
  if self.started is None:return
  window=int((time.monotonic()-self.started)//300)
  with self.latency_lock:self.latencies.setdefault(window,{}).setdefault(stage,[]).append(elapsed)
 def after_seed(self,admin,sql):
  # pg_stat_statements installs public-readable views in this fresh fixture.
  # Apply the normal prerequisite instead of bypassing the child provisioning guard.
  sql('REVOKE CREATE ON SCHEMA public FROM PUBLIC; REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC')
  # A separate, fixed 80-row register avoids crossing the product's 1000-row export cap
  # merely because a 30-minute writer keeps creating new synthetic tickets.
  self.report_business=int(sql("INSERT INTO businesses(code,display_name,status) VALUES('soak_report','Soak register','active') RETURNING id"))
  sql("INSERT INTO business_memberships(user_id,business_id,role_code) SELECT id,"+str(self.report_business)+",'ADMIN' FROM users WHERE username='admin'")
  sql("UPDATE tickets SET business_id="+str(self.report_business)+" WHERE ticket_id IN (SELECT 'audit-seed-'||n FROM generate_series(7001,7100)n WHERE n%5<>0)")
  self.report_status=None
  for index,platform in enumerate(['telegram','max','telegram']):
   token='123456:soak_native_'+str(index)+'_'+self.nonce;self.provider.register(token,platform)
   code,data,_=admin.request('/api/channels','POST',{'channel_name':'Native soak '+str(index),'platform':platform,'token':token,'is_active':True,'support_chat_id':'-100123','platform_config':{'base_url':'http://127.0.0.1:'+str(self.provider.port)} if platform=='telegram' else {},'delivery_settings':{'network_route':{'mode':'proxy','proxy':{'scheme':'http','host':'127.0.0.1','port':self.provider.port}}}})
   assert code==200,('Native channel creation',code,data[:300]);value=json.loads(data)
   assert value['infrastructure']['state']=='ready',value['infrastructure'];channel=int(value['channel']['id'])
   sql("INSERT INTO business_channel_bindings(channel_id,business_id,resolution_mode) VALUES("+str(channel)+','+str(self.business)+",'EXPLICIT_SELECTION')")
   self.native.append({'channel':channel,'platform':platform,'token':token})
 def before_traffic(self,admin,sql):
  for child in self.native:self.launch_child(child)
  for child in self.native:self.new_guest(child)
  def registered():
   return all(sql('SELECT count(*) FROM tickets WHERE channel_id='+str(channel)+' AND user_id='+str(user))=='1' and self.receipt(token,user) for channel,token,user,stamp in self.native_users)
  self.wait(registered,'native SDK questionnaire and canonical receipt on each channel',120)
  print('Native SDK registration and numbered receipts completed on all three channels',flush=True)
  self.started=time.monotonic()
  def feed():
   while not self.native_stop.wait(30):
    try:
     for child in self.native:self.new_guest(child)
    except Exception as failure:self.native_errors.append(str(failure));return
  self.native_thread=threading.Thread(target=feed,daemon=True);self.native_thread.start()
 def receipt(self,token,user):
  with self.provider.condition:return any(m['token']==token and m['user']==user and re.search(r'\b20\d{6}-\d+\b',m['text']) for m in self.provider.messages)
 def new_guest(self,child):
  user=2000000000+len(self.native_users);self.native_users.append((child['channel'],child['token'],user,time.monotonic()));self.provider.incoming(child['token'],user,'Soak initial problem')
 def launch_child(self,child):
  assert available_memory()>=384*1024*1024,'Insufficient host memory headroom; isolated fixture stopped'
  channel=child['channel'];platform=child['platform'];role='iguana_child_'+str(channel)
  if self.jar_directory:jar=self.jar_directory/('bot-'+platform+'.jar')
  else:
   jars=list((base.ROOT/'java-bot'/('bot-'+platform)/'target').glob('bot-'+platform+'-*.jar'));assert len(jars)==1;jar=jars[0]
  assert jar.is_file(),jar
  env=self.env|{k:v for k,v in self.common.items() if k.startswith(('APP_STORAGE_','APP_COORDINATION_','SPRING_DATA_REDIS_'))}
  env.update({'APP_DB_MODE':'postgresql','SPRING_DATASOURCE_URL':self.common['SPRING_DATASOURCE_URL'],'SPRING_DATASOURCE_USERNAME':role,'SPRING_DATASOURCE_PASSWORD':base.derive(self.secret,'sql',channel,platform),'APP_DB_MAX_POOL_SIZE':'20','APP_DB_MIN_IDLE':'5','APP_DB_IDLE_TIMEOUT_MS':'120000','APP_BOT_CHANNEL_ID':str(channel),'APP_BOT_PLATFORM':platform,'TELEGRAM_BOT_TOKEN':child['token'],'TELEGRAM_BOT_USERNAME':'soak_fixture_bot','TELEGRAM_BOT_API_BASE_URL':'http://127.0.0.1:'+str(self.provider.port),'GROUP_CHAT_ID':'-100123','APP_INTEGRATION_TRANSPORT_MODE':'rabbitmq','APP_PANEL_INTERNAL_API_BASE_URL':self.web,'APP_PANEL_INTERNAL_API_TOKEN':base.api_token(self,channel,platform),'APP_PANEL_INTERNAL_API_REQUEST_SIGNING_ENABLED':'true','SPRING_RABBITMQ_HOST':'127.0.0.1','SPRING_RABBITMQ_PORT':str(self.amqp),'SPRING_RABBITMQ_USERNAME':role,'SPRING_RABBITMQ_PASSWORD':base.derive(self.secret,'rabbit',channel,platform),'APP_INTEGRATION_RABBITMQ_OUTBOUND_QUEUE':'iguana.integration.outbound.feedback-prompt.'+platform+'.channel.'+str(channel)+'.bot','APP_INTEGRATION_RABBITMQ_OUTBOUND_DLQ':'iguana.integration.outbound.feedback-prompt.'+platform+'.channel.'+str(channel)+'.bot.dlq','APP_INTEGRATION_RABBITMQ_OUTBOUND_ROUTING_KEY':'integration.outbound.feedback.prompt.'+platform+'.channel.'+str(channel),'MAX_BOT_ENABLED':str(platform=='max').lower(),'MAX_BOT_TOKEN':child['token'],'MAX_CHANNEL_ID':str(channel),'MAX_SUPPORT_CHAT_ID':'-100123','SERVER_PORT':str(base.free_port()),'SERVER_ADDRESS':'127.0.0.1','APP_BOT_LOG_PATH':str(self.folder/(role+'.log'))})
  logpath=self.folder/(role+'-process.log');log=logpath.open('wb')
  args=[base.JAVA,'-Xmx192m','-Xms32m','-XX:ActiveProcessorCount=2','-Dfile.encoding=UTF-8','-Djavax.net.ssl.trustStore='+str(self.provider.trust),'-Djavax.net.ssl.trustStorePassword=fixture-only','-Dhttp.proxyHost=127.0.0.1','-Dhttp.proxyPort='+str(self.provider.port),'-Dhttps.proxyHost=127.0.0.1','-Dhttps.proxyPort='+str(self.provider.port),'-Dhttp.nonProxyHosts=127.*|localhost','-jar',jar]
  process=subprocess.Popen([str(x) for x in args],cwd=self.folder,env=env,stdout=log,stderr=subprocess.STDOUT);self.processes.append((process,log,role));child.update({'process':process,'pid':process.pid,'jar_sha256':hashlib.sha256(jar.read_bytes()).hexdigest()})
  def ready():
   assert process.poll() is None,'Native child exited: '+str(logpath)
   return bool(re.search(r'Started .+ in ',logpath.read_text(encoding='utf-8',errors='replace')))
  self.wait(ready,'native '+platform+' '+str(channel),180)
  gcpath=self.folder/(role+'-gc.log');gclog=gcpath.open('wb');jstat=base.JAVA.with_name('jstat.exe' if os.name=='nt' else 'jstat')
  gc=subprocess.Popen([str(jstat),'-gc',str(process.pid),'10000'],env=self.env,stdout=gclog,stderr=subprocess.STDOUT);self.processes.append((gc,gclog,role+'-jstat'));child['gc_path']=gcpath
 def extra_metrics(self):
  available=available_memory();assert available>=384*1024*1024,'Host memory headroom below fixture floor; no production process is stopped'
  values=[]
  for child in self.native:
   assert child['process'].poll() is None,'Native JVM stopped during soak'
   lines=child['gc_path'].read_text(encoding='utf-8',errors='replace').splitlines();gc={}
   if len(lines)>1:
    try:gc={k:float(v) for k,v in zip(lines[0].split(),lines[-1].split())}
    except ValueError:pass
   values.append({'channel':child['channel'],'platform':child['platform'],'pid':child['pid'],**process_memory(child['pid']),'heap_used_bytes':int(sum(gc.get(k,0) for k in ['S0U','S1U','EU','OU'])*1024),'gc':gc})
  result={'native_children':values,'host_available_bytes':available,'server_processes':[{'role':role,'pid':process.pid,**process_memory(process.pid)} for process,log,role in self.processes if role in ['web','worker'] and process.poll() is None]}
  if self.container_network_id:
   group=Path('/sys/fs/cgroup');result['controller_memory_bytes']=int((group/'memory.current').read_text())
   result['controller_memory_events']={k:int(v) for k,v in (line.split() for line in (group/'memory.events').read_text().splitlines())}
  return result
 def stop_extra_traffic(self):
  self.native_stop.set()
  if self.native_thread:self.native_thread.join(timeout=5)
 def verify_extended(self,sql):
  assert not self.native_errors,self.native_errors
  for channel,token,user,stamp in self.native_users:
   self.wait(lambda:sql('SELECT count(*) FROM tickets WHERE channel_id='+str(channel)+' AND user_id='+str(user))=='1' and self.receipt(token,user),'native SDK registration drain',60)
  metrics=self.extra_metrics();assert len(metrics['native_children'])==3 and all(c['gc'] for c in metrics['native_children']),'Missing native GC samples'
 def extended_report(self):
  return {'native_child_jvms':3,'native_child_profile':'Telegram x2 / MAX x1, actual executable JARs, scoped SQL/API/AMQP credentials, private non-forwarding provider fixture','fixture_heap_limits_mb':{'web':384,'worker':384,'native_child':192},'native_children':[{'channel':c['channel'],'platform':c['platform'],'pid':c['pid'],'heap_limit_mb':192,'jar_sha256':c['jar_sha256']} for c in self.native],'native_registered_guests':len(self.native_users),'native_errors':self.native_errors,'latency_windows_300s':{str(w):{k:base.quantiles(v) for k,v in stages.items()} for w,stages in self.latencies.items()},'report_slice':{'business':'dedicated synthetic register','rows':80,'historical_roots_in_operator_business':9920},'limits':'Real native SDKs against local provider fixture; excludes real messenger/network latency and browser rendering. No claim about production capacity from this resource-constrained fixture.'}


def main():
 def interrupted(signum,frame):raise KeyboardInterrupt('Fixture stop requested')
 signal.signal(signal.SIGTERM,interrupted)
 parser=argparse.ArgumentParser();parser.add_argument('--duration-seconds',type=int,default=1800);parser.add_argument('--probe',action='store_true');parser.add_argument('--bot-jar-directory',type=Path);args=parser.parse_args()
 assert (30<=args.duration_seconds<=120 if args.probe else 1800<=args.duration_seconds<=3600),'Short runs require --probe and cannot count as a full soak'
 fixture=SoakFixture(args.bot_jar_directory);report={'status':'RED','phase':'bootstrap','operators':10,'duration_seconds':args.duration_seconds,'probe':args.probe}
 try:
  fixture.start();report.update(base.scenario(fixture,args.duration_seconds))
 except BaseException as failure:report['failure']=str(failure);raise
 finally:
  try:
   fixture.stop_extra_traffic();report.update(getattr(fixture,'diagnostics',{}));report['phase']=fixture.phase;report['probe']=args.probe
   if fixture.provider:
    report['native_provider_calls']=dict(fixture.provider.calls)
    report['native_reply_preview']=[{'user':m['user'],'text':m['text'][:250]} for m in fixture.provider.messages[-12:]]
   fixture.close();report['production_controls_unchanged']=True
  finally:
   report['fixture_logs']=str(fixture.folder);target=fixture.folder/'audit-soak-390.json';target.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8');print(json.dumps({'status':report['status'],'probe':args.probe,'report':str(target),'failure':report.get('failure')},ensure_ascii=False),flush=True)
if __name__=='__main__':main()
