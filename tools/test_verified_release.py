import hashlib,subprocess,tempfile,unittest,zipfile,sys,shutil
from unittest import mock
from pathlib import Path
import importlib.util
spec=importlib.util.spec_from_file_location('release',Path(__file__).with_name('verified-release.py'));release=importlib.util.module_from_spec(spec);spec.loader.exec_module(release)
ROOT=Path(__file__).resolve().parents[1]
# Import filename uses a dash; load it explicitly below instead of the alias above.

class ProofGuardTest(unittest.TestCase):
 def setUp(self):
  parent=ROOT/'.release';parent.mkdir(exist_ok=True);self.tmp=tempfile.TemporaryDirectory(prefix='proof-test-',dir=parent);self.root=Path(self.tmp.name)
  assert self.root.resolve().parent==parent.resolve()
  for name in ['panel','bot-telegram','bot-vk','bot-max']:
   jar=self.root/'artifacts'/(name+'.jar');jar.parent.mkdir(exist_ok=True)
   with zipfile.ZipFile(jar,'w') as archive:
    archive.writestr('META-INF/MANIFEST.MF','Manifest-Version: 1.0\nMain-Class: org.springframework.boot.loader.launch.JarLauncher\nStart-Class: fixture.Main\n\n')
    archive.writestr('org/springframework/boot/loader/launch/JarLauncher.class',b'fixture')
    archive.writestr('BOOT-INF/classes/fixture/Main.class',b'fixture')
    archive.writestr('BOOT-INF/lib/dependency.jar',b'fixture')
  reports=self.root/'reports';reports.mkdir()
  for i,name in enumerate(release.CRITICAL):(reports/(str(i)+'.xml')).write_text('<testsuite name="'+name+'" tests="1" failures="0" errors="0" skipped="0"/>')
  for name in ['audit-load-380.json','audit-377-browser.json']:
   p=self.root/'gates'/name;p.parent.mkdir(exist_ok=True);p.write_text('{}')
  source=self.root/'source/a.java';source.parent.mkdir();source.write_text('fixture source')
  props={'format':'1','source.commit':'a'*40,'tests.green':'true','tests.total':str(len(release.CRITICAL)),'tests.critical':','.join(release.CRITICAL),'gate.browser':'true','gate.mixed-load':'true','load.operators':'10','tests.reproducible':'true'}
  for name in ['panel','bot-telegram','bot-vk','bot-max']:props['jar.'+name+'.sha256']=self.sha(self.root/'artifacts'/(name+'.jar'))
  (self.root/'manifest.properties').write_text(''.join(k+'='+v+'\n' for k,v in props.items()))
  self.seal()
 def tearDown(self):
  assert self.root.resolve().parent==(ROOT/'.release').resolve();self.tmp.cleanup()
 def sha(self,p):return hashlib.sha256(p.read_bytes()).hexdigest()
 def seal(self):
  (self.root/'files.sha256').write_text(''.join(self.sha(p)+'\t'+p.relative_to(self.root).as_posix()+'\n' for p in sorted(self.root.rglob('*')) if p.is_file() and p.name not in ['manifest.properties','files.sha256']))
 def verify(self):return subprocess.run(['java',str(ROOT/'tools/ReleaseProofVerifier.java'),str(self.root)],capture_output=True).returncode
 def test_complete_structural_proof_is_accepted(self):self.assertEqual(self.verify(),0)
 def test_changed_jar_cannot_enter_runtime(self):(self.root/'artifacts/panel.jar').write_bytes(b'tampered');self.assertNotEqual(self.verify(),0)
 def test_skipped_critical_regression_rejected_even_with_matching_hash(self):
  p=self.root/'reports/0.xml';p.write_text(p.read_text().replace('skipped="0"','skipped="1"'));self.seal();self.assertNotEqual(self.verify(),0)
 def test_failed_report_rejected_even_with_matching_hash(self):
  p=self.root/'reports/0.xml';p.write_text(p.read_text().replace('errors="0"','errors="1"'));self.seal();self.assertNotEqual(self.verify(),0)
 def test_source_drift_rejected(self):(self.root/'source/a.java').write_text('changed');self.assertNotEqual(self.verify(),0)
 def test_omitted_hidden_source_is_rejected(self):
  hidden=self.root/'source/.github/workflows/fixture.yml';hidden.parent.mkdir(parents=True)
  hidden.write_text('name: reviewed fixture',encoding='utf-8');self.seal()
  self.assertEqual(self.verify(),0)
  hidden.unlink()
  self.assertNotEqual(self.verify(),0)
 def test_unlisted_input_rejected(self):(self.root/'source/extra.java').write_text('unexpected');self.assertNotEqual(self.verify(),0)
 def test_missing_full_load_gate_rejected(self):
  p=self.root/'manifest.properties';p.write_text(p.read_text().replace('gate.mixed-load=true','gate.mixed-load=false'));self.assertNotEqual(self.verify(),0)
class ColdBuildInputTest(unittest.TestCase):
 def test_cold_source_copy_can_execute_a_wrapper_shared_helper(self):
  parent=ROOT/'.release';parent.mkdir(exist_ok=True)
  with tempfile.TemporaryDirectory(prefix='proof-inputs-',dir=parent) as temporary:
   fixture=Path(temporary)/'source';clone=Path(temporary)/'cold';fixture.mkdir();clone.mkdir()
   wrapper=fixture/'spring-panel/mvnw';wrapper.parent.mkdir()
   wrapper.write_text("from pathlib import Path\nimport runpy\nrunpy.run_path(Path(__file__).resolve().parents[1]/'scripts/build-fixture.py')\n",encoding='utf-8')
   helper=fixture/'scripts/build-fixture.py';helper.parent.mkdir();helper.write_text("print('shared build helper executed')\n",encoding='utf-8')
   with mock.patch.object(release,'ROOT',fixture),mock.patch.object(release,'capture',return_value='spring-panel/mvnw\nscripts/build-fixture.py'):
    for name in release.inputs():
     target=clone/name;target.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(fixture/name,target)
   result=subprocess.run([sys.executable,str(clone/'spring-panel/mvnw')],capture_output=True,text=True)
   self.assertEqual(result.returncode,0,result.stderr)
   self.assertEqual(result.stdout.strip(),'shared build helper executed')

if __name__=='__main__':unittest.main()
