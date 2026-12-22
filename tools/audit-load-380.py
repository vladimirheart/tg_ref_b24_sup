"""Isolated mixed HTTP/broker/storage acceptance. Endpoints/credentials are created here, never supplied by a caller."""
import argparse,base64,concurrent.futures,datetime,hashlib,hmac,http.cookiejar,http.server,json,math,os,re,shutil,socket,ssl,subprocess,sys,threading,time,urllib.error,urllib.parse,urllib.request,uuid
from pathlib import Path
from http.server import BaseHTTPRequestHandler,ThreadingHTTPServer
from http.cookiejar import CookieJar
ROOT=Path(__file__).resolve().parents[1]
JAVA=Path(os.environ['JAVA_HOME'])/'bin'/('java.exe' if os.name=='nt' else 'java')
KEYTOOL=JAVA.with_name('keytool.exe' if os.name=='nt' else 'keytool')
OPENER=urllib.request.build_opener(urllib.request.ProxyHandler({}))
def run(args,**kw):
 p=subprocess.run([str(x) for x in args],capture_output=True,**kw)
 if p.returncode:raise RuntimeError('Fixture command failed: '+str(args[:3])+'; '+p.stderr.decode('utf-8','replace')[-1000:])
 return p.stdout
def free_port():
 with socket.socket() as s:s.bind(('127.0.0.1',0));return s.getsockname()[1]
def http(url,method='GET',body=None,headers=None,opener=OPENER,timeout=20):
 try:
  with opener.open(urllib.request.Request(url,data=body,headers=headers or {},method=method),timeout=timeout) as r:return r.status,r.read(),r.headers
 except urllib.error.HTTPError as e:return e.code,e.read(),e.headers

def multipart(fields,files=()):
 boundary='audit380'+uuid.uuid4().hex;parts=[]
 for name,value in fields.items():parts.append(('--'+boundary+'\r\nContent-Disposition: form-data; name="'+name+'"\r\n\r\n'+str(value)+'\r\n').encode())
 for name,filename,data in files:parts.extend([('--'+boundary+'\r\nContent-Disposition: form-data; name="'+name+'"; filename="'+filename+'"\r\nContent-Type: application/octet-stream\r\n\r\n').encode(),data,b'\r\n'])
 parts.append(('--'+boundary+'--\r\n').encode());return b''.join(parts),'multipart/form-data; boundary='+boundary

class Provider:
 def __init__(self,folder):
  openssl=shutil.which('openssl') or (r'C:\Program Files\Git\usr\bin\openssl.exe' if os.name=='nt' else 'openssl')
  self.key=folder/'fixture.key';self.cert=folder/'fixture.crt';self.trust=folder/'fixture.p12'
  run([openssl,'req','-x509','-newkey','rsa:2048','-nodes','-keyout',self.key,'-out',self.cert,'-days','2','-subj','/CN=localhost','-addext','subjectAltName=DNS:api.telegram.org,DNS:api.vk.com,DNS:platform-api2.max.ru,DNS:platform-api.max.ru,DNS:api.max.ru,DNS:localhost,IP:127.0.0.1'])
  run([KEYTOOL,'-importcert','-noprompt','-alias','audit380','-file',self.cert,'-keystore',self.trust,'-storetype','PKCS12','-storepass','fixture-only'])
  self.tls=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER);self.tls.load_cert_chain(self.cert,self.key)
  self.attempts=[];self.lock=threading.Lock();self.delay=.05;self.sequence=0
  fixture=self
  class Handler(BaseHTTPRequestHandler):
   protocol_version='HTTP/1.1'
   def log_message(self,*a):pass
   def handle(self):
    try:super().handle()
    except ConnectionError:pass # Clients may close an idle keep-alive socket.
   def do_CONNECT(self):
    # This fixture never forwards: a bypass still cannot trust a real provider with our private-only truststore.
    self.send_response(200);self.end_headers();self.wfile.flush()
    try:
     secure=fixture.tls.wrap_socket(self.connection,server_side=True);Handler(secure,self.client_address,self.server)
    except (ssl.SSLError,ConnectionError,OSError):pass
    self.close_connection=True
   def respond(self):
    length=int(self.headers.get('Content-Length','0'));body=self.rfile.read(length)
    started=time.perf_counter();time.sleep(fixture.delay)
    with fixture.lock:fixture.sequence+=1;seq=fixture.sequence;fixture.attempts.append({'path':urllib.parse.urlsplit(self.path).path,'elapsed_ms':(time.perf_counter()-started)*1000})
    value=fixture.response_payload(self.path,body,self.headers,seq)
    data=json.dumps(value).encode();self.send_response(200);self.send_header('Content-Type','application/json');self.send_header('Content-Length',str(len(data)));self.end_headers();self.wfile.write(data)
   do_GET=respond;do_POST=respond
  self.server=ThreadingHTTPServer(('127.0.0.1',0),Handler);self.thread=threading.Thread(target=self.server.serve_forever,daemon=True);self.thread.start();self.port=self.server.server_port
 def response_payload(self,path,body,headers,seq):
  if path.startswith('/method/'):return {'response':seq}
  if '/messages' in path:return {'success':True,'message':{'body':{'mid':str(seq)}}}
  return {'ok':True,'result':{'message_id':seq,'id':123456,'is_bot':True,'first_name':'Fixture','username':'fixture_bot','date':int(time.time()),'chat':{'id':1,'type':'private'}}}
 def close(self):self.server.shutdown();self.server.server_close()

class NoRedirect(urllib.request.HTTPRedirectHandler):
 def redirect_request(self,*args,**kwargs):return None

class Client:
 def __init__(self,base,username,password):
  self.base=base;self.jar=CookieJar();self.opener=urllib.request.build_opener(urllib.request.ProxyHandler({}),urllib.request.HTTPCookieProcessor(self.jar),NoRedirect());self.csrf='';self.csrf_header='X-XSRF-TOKEN'
  code,body,_=http(base+'/login',opener=self.opener);assert code==200
  self.capture(body)
  code,body,headers=http(base+'/login','POST',urllib.parse.urlencode({'username':username,'password':password,'_csrf':self.csrf}).encode(),{'Content-Type':'application/x-www-form-urlencoded'},self.opener)
  assert code==302 and headers.get('Location','').endswith('/post-login'),'Fixture login failed'
  code,body,_=http(base+'/login',opener=self.opener);assert code==200;self.capture(body)
 def capture(self,body):
  text=body.decode('utf-8','replace')
  found=re.search(r'<input[^>]*name="_csrf"[^>]*value="([^"]+)"',text) or re.search(r'<meta[^>]*name="_csrf"[^>]*content="([^"]+)"',text)
  if found:self.csrf=found.group(1)
  header=re.search(r'<meta[^>]*name="_csrf_header"[^>]*content="([^"]+)"',text)
  if header:self.csrf_header=header.group(1)
 def request(self,path,method='GET',payload=None,files=(),fields=None):
  headers={'Accept':'application/json'};body=None
  if method!='GET':headers[self.csrf_header]=self.csrf
  if fields is not None:body,headers['Content-Type']=multipart(fields,files)
  elif payload is not None:body=json.dumps(payload).encode();headers['Content-Type']='application/json'
  code,data,meta=http(self.base+path,method,body,headers,self.opener);return code,data,meta

class Fixture:
 def __init__(self,diagnostic_plans=False):
  self.nonce=uuid.uuid4().hex[:12];self.folder=ROOT/'.release'/('load-'+self.nonce);self.folder.mkdir(parents=True,exist_ok=False)
  self.label='io.iguana.audit380';self.network='audit380-'+self.nonce;self.containers={};self.processes=[];self.provider=None
  self.secret=uuid.uuid4().hex+uuid.uuid4().hex;self.password='Fixture!Only380_'+self.nonce;self.diagnostic_plans=diagnostic_plans;self.phase='bootstrap'
  self.env={k:v for k,v in os.environ.items() if k.upper() in ['PATH','SYSTEMROOT','TEMP','TMP','USERPROFILE','JAVA_HOME','HOME','WINDIR','PATHEXT']}
  self.controls={}
  self.container_network_id=None
  for n in run(['docker','ps','--format','{{.Names}}']).decode().splitlines():
   if n.startswith('tg_ref_b24_sup-'):
    c=json.loads(run(['docker','inspect',n]))[0];self.controls[c['Id']]=c['Image']
 def create_provider(self):return Provider(self.folder)
 def configure_runtime(self):pass
 def after_seed(self,admin,sql):pass
 def before_traffic(self,admin,sql):pass
 def extra_metrics(self):return {}
 def stop_extra_traffic(self):pass
 def verify_extended(self,sql):pass
 def extended_report(self):return {}
 def record_latency(self,stage,elapsed):pass
 def heap_limit_mb(self,role):return 512
 def jvm_options(self,role):return []
 def network_mode(self):return 'container:'+self.container_network_id if self.container_network_id else self.network
 def port_options(self,port):return [] if self.container_network_id else ['-p','127.0.0.1::'+str(port)]
 def container(self,kind,image,port,args=(),env=None,memory='256m',cpus=1):
  name=self.network+'-'+kind
  cmd=['docker','run','--rm','-d','--name',name,'--label',self.label+'='+self.nonce,'--network',self.network_mode(),'--memory',memory,'--cpus',str(cpus),*self.port_options(port)]
  for k,v in (env or {}).items():cmd+=['-e',k+'='+v]
  identifier=run([*cmd,image,*args]).decode().strip();self.containers[kind]={'name':name,'id':identifier,'image':image}
  if self.container_network_id:return port
  mapping=run(['docker','port',name,str(port)]).decode().strip();assert re.fullmatch(r'127\.0\.0\.1:[0-9]+',mapping);return int(mapping.split(':')[1])
 def sql(self,text):
  return run(['docker','exec','-i',self.containers['pg']['name'],'psql','-XAt','-v','ON_ERROR_STOP=1','-U','audit380','-d','audit380'],input=text.encode()).decode().strip()
 def pg_pressure(self):
  lines=run(['docker','exec',self.containers['pg']['id'],'cat','/sys/fs/cgroup/memory.current','/sys/fs/cgroup/memory.swap.current','/sys/fs/cgroup/memory.events','/sys/fs/cgroup/cpu.stat','/sys/fs/cgroup/memory.pressure']).decode().splitlines()
  result={'pg_memory_bytes':int(lines[0]),'pg_swap_bytes':int(lines[1])}
  for line in lines[2:]:
   fields=line.split()
   if len(fields)==2 and fields[1].isdigit():result['pg_cgroup_'+fields[0]]=int(fields[1])
   if fields and fields[0] in ['some','full']:result['pg_memory_pressure_'+fields[0]]=dict(x.split('=',1) for x in fields[1:])
  return result
 def wait(self,condition,label,timeout=120):
  until=time.monotonic()+timeout
  while time.monotonic()<until:
   try:
    if condition():return
   except (RuntimeError,OSError,urllib.error.URLError):pass
   time.sleep(.5)
  raise RuntimeError('Fixture readiness timeout: '+label)
 def launch(self,role,port,oneshot=False):
  env=self.env|self.common|{'APP_RUNTIME_ROLE':role,'SERVER_PORT':str(port),'APP_HTTP_PORT':str(port),'APP_DB_MAX_POOL_SIZE':'15' if role=='web' else '6','APP_PANEL_LOG_PATH':str(self.folder/(role+'.log')),'APP_RUNTIME_EXIT_AFTER_MIGRATION':str(oneshot).lower()}
  log=(self.folder/(role+'-process.log')).open('wb')
  args=[JAVA,'-Xmx'+str(self.heap_limit_mb(role))+'m',*self.jvm_options(role),'-Djavax.net.ssl.trustStore='+str(self.provider.trust),'-Djavax.net.ssl.trustStorePassword=fixture-only','-Dhttp.proxyHost=127.0.0.1','-Dhttp.proxyPort='+str(self.provider.port),'-Dhttps.proxyHost=127.0.0.1','-Dhttps.proxyPort='+str(self.provider.port),'-Dhttp.nonProxyHosts=127.*|localhost','-jar',self.jar]
  process=subprocess.Popen([str(x) for x in args],cwd=self.folder,env=env,stdout=log,stderr=subprocess.STDOUT);self.processes.append((process,log,role))
  if oneshot:
   assert process.wait(timeout=180)==0,'Isolated schema migration failed; inspect '+str(log.name)
  else:
   base='http://127.0.0.1:'+str(port)
   def healthy():
    if process.poll() is not None:raise AssertionError(role+' stopped; inspect '+str(log.name))
    return http(base+'/actuator/health/readiness',timeout=2)[0]==200
   self.wait(healthy,role,180);return base
 def start(self):
  jars=list((ROOT/'spring-panel/target').glob('panel-*.jar'));assert len(jars)==1,'Build the complete panel JAR first';self.jar=self.folder/'panel-candidate.jar';shutil.copy2(jars[0],self.jar);self.jar_sha256=hashlib.sha256(self.jar.read_bytes()).hexdigest()
  images=json.loads(run([sys.executable,ROOT/'tools/audit-fixture-images.py']))
  run(['docker','network','create','--driver','bridge','--label',self.label+'='+self.nonce,self.network])
  pg_args=['postgres','-c','shared_preload_libraries=pg_stat_statements','-c','pg_stat_statements.track=all','-c','log_min_duration_statement=250','-c','log_lock_waits=on']
  if self.diagnostic_plans:pg_args+=['-c','session_preload_libraries=auto_explain','-c','auto_explain.log_min_duration=500','-c','auto_explain.log_analyze=on','-c','auto_explain.log_buffers=on','-c','auto_explain.log_timing=off','-c','auto_explain.log_format=json']
  self.pg=self.container('pg','postgres:16-alpine',5432,args=pg_args,env={'POSTGRES_DB':'audit380','POSTGRES_USER':'audit380','POSTGRES_PASSWORD':self.secret},memory='1024m',cpus=2)
  self.redis=self.container('redis','redis:7-alpine',6379,args=['redis-server','--requirepass',self.secret,'--save',''],memory='96m')
  # Publish only the management port; AMQP gets its own loopback mapping in the same container.
  name=self.network+'-rabbit';cmd=['docker','run','--rm','-d','--name',name,'--label',self.label+'='+self.nonce,'--network',self.network_mode(),'--memory','320m','--cpus','1',*self.port_options(5672),*self.port_options(15672),'-e','RABBITMQ_DEFAULT_USER=audit380','-e','RABBITMQ_DEFAULT_PASS='+self.secret,'-e','RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS=+S 1:1 +A 4 +sbwt none +sbwtdcpu none +sbwtdio none','rabbitmq:3.13-management-alpine']
  if self.container_network_id:cmd[-1:-1]=['-e','RABBITMQ_NODENAME=rabbit@localhost']
  identifier=run(cmd).decode().strip();self.containers['rabbit']={'name':name,'id':identifier,'image':'rabbitmq:3.13-management-alpine'}
  self.amqp=5672 if self.container_network_id else int(run(['docker','port',name,'5672']).decode().strip().split(':')[1]);self.rabbit_http=15672 if self.container_network_id else int(run(['docker','port',name,'15672']).decode().strip().split(':')[1])
  self.s3=self.container('minio',images['server'],9000,args=['server','/data'],env={'MINIO_ROOT_USER':'audit380','MINIO_ROOT_PASSWORD':self.secret},memory='320m')
  self.wait(lambda:self.sql('SELECT 1')=='1','postgres')
  self.sql('CREATE EXTENSION pg_stat_statements')
  self.wait(lambda:http('http://127.0.0.1:'+str(self.rabbit_http)+'/api/overview',headers={'Authorization':'Basic '+base64.b64encode(('audit380:'+self.secret).encode()).decode()})[0]==200,'rabbit')
  self.wait(lambda:http('http://127.0.0.1:'+str(self.s3)+'/minio/health/live')[0]==200,'minio')
  run(['docker','run','--rm','--label',self.label+'='+self.nonce,'--network',self.network_mode(),'--entrypoint','sh',images['client'],'-c','mc alias set local http://'+('127.0.0.1' if self.container_network_id else self.containers['minio']['name'])+':9000 audit380 '+self.secret+' && mc mb --ignore-existing local/audit380'])
  self.provider=self.create_provider()
  shared=self.folder/'shared';shared.mkdir();(shared/'settings.json').write_text(json.dumps({'bot_settings':{'active_template_id':'fixture-global','question_templates':[{'id':'fixture-global','name':'Legacy','question_flow':[{'id':'global','type':'text','order':1,'text':'Global fixture'}]},{'id':'fixture-business','name':'Business fixture','question_flow':[{'id':'free','type':'text','order':1,'text':'Fixture question'}]}]}}));(shared/'bot_credentials.json').write_text('[]')
  # Resolve supervisor paths inside this nonce, including shutdown PID-file cleanup.
  # Never let an isolated application discover a checked-out java-bot/run directory.
  (self.folder/'java-bot').mkdir()
  self.common={
   'APP_DB_MODE':'postgresql','SPRING_DATASOURCE_URL':'jdbc:postgresql://127.0.0.1:'+str(self.pg)+'/audit380','SPRING_DATASOURCE_USERNAME':'audit380','SPRING_DATASOURCE_PASSWORD':self.secret,
   'SPRING_RABBITMQ_HOST':'127.0.0.1','SPRING_RABBITMQ_PORT':str(self.amqp),'SPRING_RABBITMQ_USERNAME':'audit380','SPRING_RABBITMQ_PASSWORD':self.secret,
   'APP_INTEGRATION_TRANSPORT_MODE':'rabbitmq','APP_COORDINATION_MODE':'redis','APP_COORDINATION_LEASE_NAMESPACE':'audit380-'+self.nonce,'SPRING_DATA_REDIS_HOST':'127.0.0.1','SPRING_DATA_REDIS_PORT':str(self.redis),'SPRING_DATA_REDIS_PASSWORD':self.secret,
   'APP_UI_EVENT_FANOUT_MODE':'redis','APP_UI_EVENT_FANOUT_CHANNEL':'audit380:'+self.nonce,
   'APP_STORAGE_OBJECT_MODE':'s3','APP_STORAGE_OBJECT_BUCKET':'audit380','APP_STORAGE_OBJECT_REGION':'us-east-1','APP_STORAGE_OBJECT_ENDPOINT':'http://127.0.0.1:'+str(self.s3),'APP_STORAGE_OBJECT_ACCESS_KEY':'audit380','APP_STORAGE_OBJECT_SECRET_KEY':self.secret,'APP_STORAGE_OBJECT_PATH_STYLE_ACCESS':'true','APP_STORAGE_OBJECT_KEY_PREFIX':self.nonce,
   'APP_STORAGE_ATTACHMENTS':str(self.folder/'attachments'),'APP_PANEL_LOG_DIR':str(self.folder/'logs'),'SHARED_CONFIG_DIR':str(shared),
   'APP_INTERNAL_BOT_API_TOKEN':self.secret,'APP_INTERNAL_BOT_API_SIGNATURE_SECRET':self.secret,'APP_INTERNAL_BOT_API_REQUIRE_REQUEST_SIGNATURE':'true','APP_SECURITY_REMEMBER_ME_KEY':self.secret,
   'APP_SECURITY_BOOTSTRAP_ADMIN_USERNAME':'admin','APP_SECURITY_BOOTSTRAP_ADMIN_PASSWORD':self.password,'APP_BOT_AUTO_START_ENABLED':'false','MONITORING_CREDENTIALS_MASTER_KEY':base64.b64encode(bytes.fromhex(self.secret)).decode(),
   'APP_MULTIBUSINESS_FOUNDATION_ENABLED':'true','APP_MULTIBUSINESS_TICKET_WRITE_REQUIRES_BUSINESS':'true','APP_MULTIBUSINESS_SHARED_CHANNEL_RESOLUTION':'true','APP_MULTIBUSINESS_GENERAL_CHANNEL_RESOLUTION':'true','APP_MULTIBUSINESS_GENERAL_TICKET_QUEUE':'true','APP_MULTIBUSINESS_STRICT_READ_SCOPE':'false',
   'APP_REGISTRATION_NOTICES_PROTOCOL_V2_ENABLED':'true','APP_INTEGRATION_OUTBOX_DISPATCH_INTERVAL_MS':'250','PANEL_UI_EVENT_OUTBOX_WATCH_INTERVAL_MS':'250',
   'PANEL_MONITORING_HISTORY_RETENTION_INITIAL_DELAY_MS':'3600000','PANEL_OBSERVABILITY_PRODUCTION_READINESS_INITIAL_DELAY_MS':'3600000'}
  self.configure_runtime()
  self.launch('db-migrate',free_port(),True);self.web=self.launch('web',free_port())
  print('Isolated web ready; infrastructure endpoints are nonce-owned loopback ports',flush=True)
 def close(self):
  for process,log,role in reversed(self.processes):
   if process.poll() is None:
    process.terminate()
    try:process.wait(timeout=20)
    except subprocess.TimeoutExpired:process.kill();process.wait(timeout=10)
   log.close()
  if self.provider:self.provider.close()
  for item in reversed(list(self.containers.values())):
   try:
    c=json.loads(run(['docker','inspect',item['id']]))[0];assert c['Config']['Labels'].get(self.label)==self.nonce
    if item is self.containers.get('pg'):
     output=subprocess.run(['docker','logs',item['id']],capture_output=True);(self.folder/'postgres.log').write_bytes(output.stdout+output.stderr)
    run(['docker','stop','--time','5',item['id']])
   except RuntimeError:pass
  try:
   network=json.loads(run(['docker','network','inspect',self.network]))[0];assert network['Labels'].get(self.label)==self.nonce and not network['Containers'];run(['docker','network','rm',self.network])
  except RuntimeError:pass
  if hasattr(self,'jar') and self.jar.exists():
   assert self.jar.resolve().parent==self.folder.resolve() and self.jar.name=='panel-candidate.jar';self.jar.unlink()
  for ident,image in self.controls.items():
   c=json.loads(run(['docker','inspect',ident]))[0];assert c['Image']==image and c['State']['Running'],'Production control changed during fixture run'

class Sql:
 def __init__(self,fixture):
  self.lock=threading.Lock();self.errors=(fixture.folder/'psql-errors.log').open('wb')
  self.process=subprocess.Popen(['docker','exec','-i',fixture.containers['pg']['name'],'psql','-XAt','-v','ON_ERROR_STOP=1','-U','audit380','-d','audit380'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=self.errors,text=True,encoding='utf-8',bufsize=1)
  self('SET statement_timeout=15000')
 def __call__(self,sql):
  with self.lock:
   marker='audit380_end_'+uuid.uuid4().hex;self.process.stdin.write(sql.rstrip(';')+';\n\\echo '+marker+'\n');self.process.stdin.flush();lines=[]
   while True:
    line=self.process.stdout.readline()
    if not line:raise RuntimeError('Isolated SQL failed; inspect psql-errors.log')
    if line.strip()==marker:return '\n'.join(lines).strip()
    # psql command tags are kept out of JSON/scalar callers.
    if not re.match(r'^(?:INSERT|UPDATE|DELETE|SET|CREATE|DO|ALTER|TRUNCATE)\b',line):lines.append(line.rstrip('\n'))
 def close(self):
  try:self.process.stdin.close()
  except OSError:
   if self.process.poll() is None:raise
  finally:self.process.wait(timeout=10);self.errors.close()

def quote(value):return "'"+str(value).replace("'","''")+"'"
def derive(secret,domain,channel,platform):return hmac.new(secret.encode(),('iguana-child-v1\n'+domain+'\n'+platform+'\n'+str(channel)+'\n'+secret).encode(),hashlib.sha256).hexdigest()
def api_token(f,channel,platform):return 'iguana-child-v1:'+platform+':'+str(channel)+':'+derive(f.secret,'api',channel,platform)
def bot_headers(f,channel,platform,path):
 token=api_token(f,channel,platform);stamp=datetime.datetime.now(datetime.timezone.utc).isoformat();canonical='GET\n'+path+'\n'+stamp+'\n'+hashlib.sha256(b'').hexdigest()
 return {'X-Iguana-Bot-Api-Token':token,'X-Iguana-Request-Timestamp':stamp,'X-Iguana-Request-Signature':hmac.new(token.encode(),canonical.encode(),hashlib.sha256).hexdigest()}
def rabbit(f,path,method='GET',payload=None,username='audit380',password=None):
 auth=base64.b64encode((username+':'+(password or f.secret)).encode()).decode();body=None if payload is None else json.dumps(payload).encode()
 code,data,_=http('http://127.0.0.1:'+str(f.rabbit_http)+path,method,body,{'Authorization':'Basic '+auth,'Content-Type':'application/json'})
 assert code in [200,201,204],('Fixture broker request failed',path,code);return json.loads(data) if data else None

def seed(f,sql):
 # Ten real accounts with page rights and one explicit business membership; no admin shortcut during operator traffic.
 sql("INSERT INTO users(username,password,role_id) SELECT 'audit_op_'||n,password,NULL FROM users CROSS JOIN generate_series(0,9)n WHERE username='admin';"+
  "INSERT INTO user_authorities(user_id,authority) SELECT u.id,a FROM users u CROSS JOIN unnest(ARRAY['PAGE_DIALOGS','PAGE_CLIENTS','PAGE_TASKS','PAGE_DASHBOARD'])a WHERE u.username LIKE 'audit_op_%';"+
  "INSERT INTO business_memberships(user_id,business_id,role_code) SELECT u.id,b.id,'OPERATOR' FROM users u CROSS JOIN businesses b WHERE u.username LIKE 'audit_op_%' AND b.code='sushi';"+
  "INSERT INTO shared_work_grants(user_id,can_read,can_create_task,can_create_project) SELECT id,TRUE,TRUE,FALSE FROM users WHERE username LIKE 'audit_op_%'")
 business=int(sql("SELECT id FROM businesses WHERE code='sushi'"));f.business=business
 sql("INSERT INTO business_memberships(user_id,business_id,role_code) SELECT id,"+str(business)+",'ADMIN' FROM users WHERE username='admin'")
 network=json.dumps({'network_route':{'mode':'proxy','proxy':{'scheme':'http','host':'127.0.0.1','port':f.provider.port}}})
 channels=[]
 for index,platform in enumerate(['telegram','vk','max']*2):
  token='123456:fixture_only_'+platform+'_'+str(index)+'_'+f.nonce;platform_cfg=json.dumps({'base_url':'http://127.0.0.1:'+str(f.provider.port)}) if platform=='telegram' else '{}'
  channel=int(sql("INSERT INTO channels(token,channel_name,platform,is_active,support_chat_id,platform_config,delivery_settings) VALUES("+','.join([quote(token),quote('Fixture '+platform),quote(platform),'TRUE',quote('2000000123' if platform=='vk' else '-100123'),quote(platform_cfg),quote(network)])+") RETURNING id"))
  channels.append((channel,platform,token));role='iguana_child_'+str(channel)
  sql("INSERT INTO business_channel_bindings(channel_id,business_id,resolution_mode) VALUES("+str(channel)+','+str(business)+','+quote('EXPLICIT_SELECTION' if index<3 else 'SINGLE_BUSINESS')+"); INSERT INTO bot_child_principals(role_name,channel_id,platform) VALUES("+quote(role)+','+str(channel)+','+quote(platform)+')')
  rabbit(f,'/api/users/'+role,'PUT',{'password':derive(f.secret,'rabbit',channel,platform),'tags':'management'})
  rabbit(f,'/api/permissions/%2F/'+role,'PUT',{'configure':'^$','write':'^iguana.integration.inbound$','read':'^$'})
 f.channels=channels
 # The real signed MVC guard must authorize only its own channel, including the new capability route.
 own,platform,_=channels[0];other=channels[1][0]
 path='/internal/api/bot/channels/'+str(other)+'/delivery-capabilities'
 assert http(f.web+path,headers=bot_headers(f,own,platform,path))[0]==403,'Cross-channel capability request was not fenced'
 channel=channels[0][0]
 sql(f"""INSERT INTO messages(group_msg_id,user_id,ticket_id,channel_id,problem,business,created_at,username,client_name)
 SELECT n,100000+n,'audit-seed-'||n,{channel},'Fixture problem','Fixture',CURRENT_TIMESTAMP-INTERVAL '10 minutes','fixture'||n,'Fixture client '||n FROM generate_series(1,10000)n;
 INSERT INTO tickets(user_id,ticket_id,group_msg_id,channel_id,ticket_public_id,business_id,status,created_at,resolved_at)
 SELECT 100000+n,'audit-seed-'||n,n,{channel},md5('audit-seed-'||n),{business},CASE WHEN n%20=1 THEN 'open' WHEN n%5=0 THEN 'pending' ELSE 'resolved' END,
  CASE WHEN n%5=0 THEN CURRENT_TIMESTAMP ELSE CURRENT_TIMESTAMP-INTERVAL '10 minutes' END,
  CASE WHEN n%5=0 OR n%20=1 THEN NULL ELSE CURRENT_TIMESTAMP-INTERVAL '5 minutes' END FROM generate_series(1,10000)n;
 INSERT INTO chat_history(user_id,sender,message,timestamp,ticket_id,message_type,channel_id,ticket_owner_user_id)
 SELECT 100000+n,CASE WHEN part=1 THEN 'user' ELSE 'fixture_operator' END,'Fixture history',CURRENT_TIMESTAMP-INTERVAL '9 minutes',
 'audit-seed-'||n,'text',{channel},100000+n FROM generate_series(1,10000)n CROSS JOIN generate_series(1,3)part;
 """)
 sql("ANALYZE") # Include empty joined tables: missing statistics can trigger a costly JIT plan after bulk fixture setup.
 return channels

def publish(f,event,channel,platform,routing=None):
 role='iguana_child_'+str(channel);body=json.dumps(event,separators=(',',':'),ensure_ascii=False).encode();digest=hashlib.sha256(body).hexdigest()
 signature=hmac.new(api_token(f,channel,platform).encode(),('iguana-child-event-v1\n'+role+'\n'+digest).encode(),hashlib.sha256).hexdigest()
 result=rabbit(f,'/api/exchanges/%2F/iguana.integration.inbound/publish','POST',{'properties':{'content_type':'application/json','delivery_mode':2,'user_id':role,'headers':{'X-Iguana-Child-Event-Signature':signature}},'routing_key':routing or 'integration.inbound.ticket.created','payload':body.decode(),'payload_encoding':'string'},role,derive(f.secret,'rabbit',channel,platform))
 assert result['routed'],'Synthetic bot event was not routed'

def quantiles(values):
 ordered=sorted(values)
 return {'count':len(ordered),'p50_ms':round(ordered[max(0,math.ceil(.5*len(ordered))-1)],1),'p95_ms':round(ordered[max(0,math.ceil(.95*len(ordered))-1)],1),'p99_ms':round(ordered[max(0,math.ceil(.99*len(ordered))-1)],1),'max_ms':round(max(ordered),1)} if ordered else {'count':0}

def scenario(f,duration):
 sql=Sql(f);stop=threading.Event();samples={};errors=[];sample_lock=threading.Lock();sse=[];snapshots=[];drain_snapshots=[];roots=[];inflight={};sse_clients=set();sse_seen=set()
 def measure(stage,call,expected=(200,)):
  start=time.perf_counter()
  try:code,data,headers=call()
  except Exception as failure:raise RuntimeError(stage+' failed after '+str(round((time.perf_counter()-start)*1000))+' ms: '+type(failure).__name__+': '+str(failure)) from failure
  elapsed=(time.perf_counter()-start)*1000
  f.record_latency(stage,elapsed)
  with sample_lock:samples.setdefault(stage,[]).append(elapsed)
  if code not in expected:raise AssertionError(stage+' returned '+str(code)+' '+data.decode('utf-8','replace')[:180])
  return data
 try:
  seed(f,sql);admin=Client(f.web,'admin',f.password)
  measure('bind_questionnaire',lambda:admin.request('/api/business-admin/question-templates/businesses/'+str(f.business),'PUT',{'templateId':'fixture-business'}))
  f.after_seed(admin,sql)
  f.worker=f.launch('worker',free_port());print('Isolated worker ready after historical seed',flush=True)
  f.before_traffic(admin,sql)
  operators=[Client(f.web,'audit_op_'+str(n),f.password) for n in range(10)]
  tasks=[]
  for n,c in enumerate(operators):
   value=json.loads(measure('task_create',lambda c=c,n=n:c.request('/api/tasks','POST',fields={'title':'Fixture task '+str(n),'body_html':'<p>fixture</p>','assignee':'audit_op_'+str(n),'status':'Новая'})))
   tasks.append(value['id'])
  sql('SELECT pg_stat_statements_reset()')
  # The same two pages are timed once from a cold rendering cache and throughout the warm traffic.
  for c in operators:
   measure('cold_dialogs',lambda c=c:c.request('/dialogs'));measure('cold_clients',lambda c=c:c.request('/clients'))
  def stream(c):
   try:
    request=urllib.request.Request(f.web+'/api/events/stream',headers={'Accept':'text/event-stream'})
    response=c.opener.open(request,timeout=35);sse.append(response)
    with sample_lock:sse_clients.add(id(c))
    while not stop.is_set():
     line=response.readline()
     if not line:break
     if line.startswith(b'event:'):
      with sample_lock:samples.setdefault('sse_events',[]).append(0)
     if line.startswith(b'data:'):
      try:payload=json.loads(line[5:]);raw=payload.get('ticketId')
      except (ValueError,TypeError):continue
      with sample_lock:
       if raw in inflight and (id(c),raw) not in sse_seen:
        sse_seen.add((id(c),raw));samples.setdefault('sse_delivery',[]).append((time.perf_counter()-inflight[raw])*1000)
   except (OSError,ValueError,AttributeError) as failure:
    if not stop.is_set():
     with sample_lock:errors.append('SSE stream failed: '+str(failure))
     stop.set()
  threads=[threading.Thread(target=stream,args=(c,),daemon=True) for c in operators]
  for thread in threads:thread.start()
  f.wait(lambda:len(sse_clients)==10,'ten authenticated SSE subscribers',15)
  file_data=bytes(range(256))*1024
  completed_slots={n:set() for n in range(10)}
  f.phase='mixed_traffic';deadline=time.monotonic()+duration
  def operator(n,c):
   count=0
   while time.monotonic()<deadline and not stop.is_set():
    try:
     slot=count%6
     if slot==0:measure('dialogs_list',lambda:c.request('/api/dialogs?page=1&page_size=20'))
     elif slot==1:measure('clients_search',lambda:c.request('/clients?q=Fixture&sort=last&direction=desc'))
     elif slot==2:measure('dialog_card',lambda:c.request('/api/dialog-ticket/workspace?ticketId=audit-seed-'+str(5*(n+1))+'&channelId='+str(f.channels[0][0])))
     elif slot==3:measure('task_list',lambda:c.request('/api/tasks'))
     elif slot==4:measure('task_chat',lambda:c.request('/api/tasks/'+str(tasks[n])+'/comments'))
     else:
      response=measure('file_upload',lambda:c.request('/api/tasks/'+str(tasks[n])+'/comments','POST',fields={'html':'<p>fixture file</p>'},files=[('files','fixture.bin',file_data)]))
      links=re.findall(r'/api/tasks/[0-9]+/attachments/[^"<\\\s]+',response.decode())
      assert links,'Attachment link missing from persisted comment'
      downloaded=measure('file_download',lambda:c.request(links[0].replace('\\/','/')))
      assert hashlib.sha256(downloaded).digest()==hashlib.sha256(file_data).digest(),'Attachment integrity mismatch'
     with sample_lock:completed_slots[n].add(slot)
     count+=1;time.sleep(.35)
    except Exception as failure:
     with sample_lock:errors.append(str(failure))
     stop.set();return
  def bots():
   n=0
   while time.monotonic()<deadline and not stop.is_set():
    try:
     channel,platform,token=f.channels[n%6];selected=n%6<3;user=900000+n;raw=str(uuid.uuid4());now=datetime.datetime.now(datetime.timezone.utc).isoformat();path='/internal/api/bot/channels/'+str(channel)
     cap='/internal/api/bot/channels/'+str(channel)+'/delivery-capabilities'
     capability=json.loads(measure('delivery_capability',lambda:http(f.web+cap,headers=bot_headers(f,channel,platform,cap))))
     assert capability=={'channelId':channel,'registrationNotices':2},'V2 capability not available through the signed child boundary'
     selection=None
     if selected:
      choices_path=path+'/questionnaire/choices?forStart=true'
      choices=json.loads(measure('questionnaire_read',lambda:http(f.web+choices_path,headers=bot_headers(f,channel,platform,choices_path))))
      selection_path=path+'/questionnaire/selection?businessId='+str(f.business)+'&catalogSha256='+choices['catalogSha256']+'&forStart=true'
      selection=json.loads(measure('questionnaire_selection',lambda:http(f.web+selection_path,headers=bot_headers(f,channel,platform,selection_path))))
     else:measure('channel_without_questionnaire',lambda:http(f.web+path,headers=bot_headers(f,channel,platform,path)))
     event={'eventId':str(uuid.uuid4()),'eventKind':'ticket.created.initial_contact','platform':platform,'channelId':channel,'ticketId':raw,'userId':user,'userIdentity':str(user),'username':'fixture_guest','clientName':'Fixture guest','business':'Fixture','problem':'Fixture problem','businessId':f.business,'occurredAt':now,'attributes':[],'historyEntries':[{'userId':user,'text':'Fixture problem','messageType':'text','providerMessageId':str(n+1),'occurredAt':now}],'receiptDelivery':'PARENT_V2','registrationNotice':{'summaryBody':'Новая заявка (номер ожидается)\nFixture problem','legacyVkPrompt':None,'supportChatId':'2000000123' if platform=='vk' else '-100123','tokenSha256':hashlib.sha256(token.encode()).hexdigest(),'queuedAt':now,'legacyVkRecipient':None}}
     if selected:
      event['receiptDelivery']='PARENT_V1';event.pop('registrationNotice') # Selected SDK flows have never enabled a legacy support-chat relay.
      for key in ['scopeKind','scopeSelectionSource','questionTemplateId','templateSha256','catalogSha256']:event[key]=selection[key]
      event['attributes']=[{'questionId':'free','attributeKey':'free','questionText':'Fixture question','inputType':'text','valueId':None,'valueLabel':None,'valueText':'Fixture answer','includeInDashboard':True}]
     started=time.perf_counter()
     with sample_lock:inflight[raw]=started
     publish(f,event,channel,platform)
     found=''
     until=time.monotonic()+15
     while time.monotonic()<until:
      found=sql('SELECT ticket_public_id FROM tickets WHERE ticket_id='+quote(raw))
      if found:break
      time.sleep(.05)
     assert found,'Broker registration did not commit within 15 seconds'
     with sample_lock:samples.setdefault('bot_registration_commit',[]).append((time.perf_counter()-started)*1000);roots.append((raw,channel,user,found))
     # Actual operator reply uses the normal controller and provider handoff, not SQL writes.
     c=operators[n%10];measure('operator_reply',lambda:c.request('/api/dialogs/'+raw+'/reply','POST',{'message':'Fixture operator reply'}))
     active={'eventId':str(uuid.uuid4()),'eventKind':'client_message.active_ticket','platform':platform,'channelId':channel,'ticketId':raw,'userId':user,'userIdentity':str(user),'username':'fixture_guest','clientName':'Fixture guest','text':'Fixture active message '+str(n),'messageType':'text','providerMessageId':str(10000+n),'occurredAt':datetime.datetime.now(datetime.timezone.utc).isoformat()}
     active_started=time.perf_counter();publish(f,active,channel,platform,'integration.inbound.'+platform)
     f.wait(lambda:sql('SELECT count(*) FROM chat_history WHERE ticket_id='+quote(raw)+' AND message='+quote(active['text']))=='1','active inbound message',15)
     with sample_lock:samples.setdefault('client_message_commit',[]).append((time.perf_counter()-active_started)*1000)
     if n==0:
      publish(f,event,channel,platform);publish(f,active,channel,platform,'integration.inbound.'+platform)
      # Replays use identical event IDs; the final SQL check proves the history effect remains unique.

     n+=1;time.sleep(.5)
    except Exception as failure:
     with sample_lock:errors.append(str(failure))
     stop.set();return
  def reports():
   while time.monotonic()<deadline and not stop.is_set():
    try:
     data=measure('report_export',lambda:admin.request('/api/settings/report-register/export','POST',{'periodDays':1,'businessId':getattr(f,'report_business',f.business),'status':getattr(f,'report_status','open')}));assert len(data)>100,'Empty fixture register'
     stop.wait(10)
    except Exception as failure:
     with sample_lock:errors.append(str(failure))
     stop.set();return
  def monitor():
   while time.monotonic()<deadline and not stop.is_set():
    try:
     value=json.loads(sql("SELECT json_build_object('idle_in_transaction',count(*) FILTER(WHERE state='idle in transaction'),'lock_waiters',count(*) FILTER(WHERE wait_event_type='Lock')) FROM pg_stat_activity WHERE datname=current_database()"))
     value['seconds']=round(duration-(deadline-time.monotonic()),1)
     value.update(f.pg_pressure())
     for role,base in [('web',f.web),('worker',f.worker)]:
      code,data,_=http(base+'/actuator/prometheus',timeout=10);assert code==200
      text=data.decode()
      for metric in ['pending','active','idle','max']:
       value[role+'_'+metric]=sum(float(line.rsplit(' ',1)[1]) for line in text.splitlines() if line.startswith('hikaricp_connections_'+metric+'{'))
      for metric in ['process_cpu_usage','process_resident_memory_bytes','jvm_threads_live_threads']:
       value[role+'_'+metric]=sum(float(line.rsplit(' ',1)[1]) for line in text.splitlines() if line.startswith(metric+' ') or line.startswith(metric+'{'))
      value[role+'_heap_bytes']=sum(float(line.rsplit(' ',1)[1]) for line in text.splitlines() if line.startswith('jvm_memory_used_bytes{') and 'area="heap"' in line)
     value.update(f.extra_metrics());snapshots.append(value);stop.wait(2)
    except Exception as failure:
     with sample_lock:errors.append(str(failure))
     stop.set();return
  with concurrent.futures.ThreadPoolExecutor(max_workers=13) as pool:
   jobs=[pool.submit(operator,n,c) for n,c in enumerate(operators)]+[pool.submit(bots),pool.submit(reports),pool.submit(monitor)]
   for job in jobs:job.result()
  f.stop_extra_traffic()
  stop.set()
  for response in sse:response.close()
  assert not errors,errors[:5]
  required=['dialogs_list','clients_search','dialog_card','task_list','task_chat','file_upload','file_download','questionnaire_read','questionnaire_selection','channel_without_questionnaire','bot_registration_commit','operator_reply','report_export','sse_events','sse_delivery','client_message_commit']
  assert all(samples.get(n) for n in required),'Missing load stages: '+str([n for n in required if not samples.get(n)])
  f.phase='drain';f.wait(lambda:int(sql("SELECT count(*) FROM client_ticket_receipt_delivery WHERE state<>'SENT'"))==0,'receipt drain',90)
  f.wait(lambda:sql("SELECT count(*) FROM registration_notice_delivery WHERE state<>'SENT'")=='0','notice drain',90)
  assert all(snap['web_max']==15 and snap['worker_max']==6 for snap in snapshots),'Effective JDBC pool size differs from the declared test profile'
  assert all(snap.get('pg_cgroup_oom_kill',0)==0 for snap in snapshots),'PostgreSQL fixture hit an OOM kill'
  assert not any(all(snap[role+'_pending']>0 for snap in snapshots[i:i+5]) for role in ['web','worker'] for i in range(max(0,len(snapshots)-4))),'Sustained JDBC queue under the nominal profile'
  assert sql("SELECT count(*) FROM chat_history WHERE message='Fixture active message 0'")=='1','Duplicate inbound event effect'
  assert len(sse_clients)==10 and len({root[1] for root in roots})==6,'The mixed profile did not exercise all platform/questionnaire pairs'
  assert all(len(slots)==6 for slots in completed_slots.values()),'Not every operator completed all six UI operations'
  f.verify_extended(sql)
  final={};empty_samples=0;drain_started=time.monotonic()
  def jdbc_released():
   nonlocal final,empty_samples
   observed=json.loads(sql("""WITH activity AS MATERIALIZED (
    SELECT pid,application_name,state,wait_event_type,wait_event,query_id::text AS query_id,
     round((extract(epoch FROM clock_timestamp()-xact_start)*1000)::numeric,1) AS transaction_age_ms,
     round((extract(epoch FROM clock_timestamp()-state_change)*1000)::numeric,1) AS state_age_ms
    FROM pg_stat_activity WHERE datname=current_database())
    SELECT json_build_object('counts',json_build_object(
     'idle_in_transaction',count(*) FILTER(WHERE state='idle in transaction'),
     'lock_waiters',count(*) FILTER(WHERE wait_event_type='Lock')),
     'transactions',COALESCE((SELECT json_agg(detail) FROM (
      SELECT * FROM activity WHERE state='idle in transaction' OR wait_event_type='Lock'
      ORDER BY transaction_age_ms DESC NULLS LAST LIMIT 20) detail),'[]'::json)) FROM activity"""))
   final=observed['counts'];observed['seconds']=round(time.monotonic()-drain_started,3);drain_snapshots.append(observed)
   empty_samples=empty_samples+1 if final=={'idle_in_transaction':0,'lock_waiters':0} else 0
   return empty_samples>=2
  # Background jobs continue running: require two actually empty samples after bounded settling,
  # rather than treating an instantaneous between-statements state as a leaked transaction.
  f.wait(jdbc_released,'JDBC release after traffic drain',30)
  assert final=={'idle_in_transaction':0,'lock_waiters':0},final
  f.phase='complete';top_sql=json.loads(sql("SELECT coalesce(json_agg(r),'[]'::json) FROM (SELECT left(query,700) query,calls,round(total_exec_time::numeric,2) total_ms,round(mean_exec_time::numeric,2) mean_ms,rows,shared_blks_hit,shared_blks_read FROM pg_stat_statements WHERE dbid=(SELECT oid FROM pg_database WHERE datname=current_database()) ORDER BY total_exec_time DESC LIMIT 15)r"))
  return {'status':'GREEN','profile':'10 authenticated operators + signed Telegram/VK/MAX ingress + real web/worker/PostgreSQL/Rabbit/Redis/MinIO + non-forwarding provider fixture','operators':10,'duration_seconds':duration,'seed_tickets':10000,'seed_history_rows':30000,'pools':{'web':15,'worker':6},'provider_stub_only':True,'native_child_jvms':0,'jar_sha256':f.jar_sha256,'sse_subscribers':len(sse_clients),'questionnaire_profiles':['selected business questionnaire with frozen provenance','registration without questionnaire attributes'],'stages':{k:quantiles(v) for k,v in samples.items()},'snapshots':snapshots,'final_db':final,'top_sql':top_sql,'created_tickets':len(roots),'provider_attempts':len(f.provider.attempts),'errors':errors,'limits':'Includes server HTTP, signed bot ingress, broker and storage; excludes real messenger latency, child JVM memory and browser rendering.',**f.extended_report()}
 finally:
  f.stop_extra_traffic()
  stop.set()
  for response in sse:
   try:response.close()
   except OSError:pass
  f.diagnostics={'stages':{k:quantiles(v) for k,v in samples.items()},'snapshots':snapshots,'drain_snapshots':drain_snapshots,'errors':errors}
  try:f.diagnostics['top_sql']=json.loads(sql("SELECT coalesce(json_agg(r),'[]'::json) FROM (SELECT left(query,700) query,calls,round(total_exec_time::numeric,2) total_ms,round(mean_exec_time::numeric,2) mean_ms,rows,shared_blks_hit,shared_blks_read FROM pg_stat_statements ORDER BY total_exec_time DESC LIMIT 15)r"))
  except Exception as diagnostic_error:f.diagnostics['diagnostic_error']=str(diagnostic_error)
  sql.close()

def main():
 parser=argparse.ArgumentParser();parser.add_argument('--duration-seconds',type=int,default=120);parser.add_argument('--diagnostic-plans',action='store_true');args=parser.parse_args();assert 10<=args.duration_seconds<=3600
 fixture=Fixture(args.diagnostic_plans);report={'status':'RED','phase':'bootstrap','operators':10,'duration_seconds':args.duration_seconds}
 try:
  fixture.start();report=scenario(fixture,args.duration_seconds)
 except BaseException as failure:report['failure']=str(failure);raise
 finally:
  try:
   report.update(getattr(fixture,'diagnostics',{}));report['phase']=fixture.phase;report['diagnostic_plans']=fixture.diagnostic_plans;report['fixture_resources']={'postgres_cpus':2,'postgres_memory_mb':1024,'web_heap_mb':512,'worker_heap_mb':512,'operator_think_ms':350,'provider_delay_ms':50};fixture.close();report['production_controls_unchanged']=True
  finally:
   report['fixture_logs']=str(fixture.folder);target=ROOT/'spring-panel/target/audit-load-380.json';target.parent.mkdir(exist_ok=True);target.write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
   print(json.dumps({k:v for k,v in report.items() if k not in ['stages','snapshots','top_sql']},ensure_ascii=False),flush=True)
if __name__=='__main__':main()
