"""Build the pinned upstream MinIO releases for isolated tests; never touch production containers."""
import hashlib,json,subprocess,sys
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
CONTEXT=ROOT/'docker/fixtures/minio'
REVISIONS={'server':'7ced9663e6a791fef9dc6be798ff24cda9c730ac','client':'ee72571936f15b0e65dc8b4a231a4dd445e5ccb6'}

def ensure():
 recipe=hashlib.sha256((CONTEXT/'Dockerfile').read_bytes().replace(b'\r\n',b'\n')).hexdigest()
 result={}
 for target,revision in REVISIONS.items():
  image='iguana-audit-'+('minio' if target=='server' else 'mc')+':source-'+recipe[:16]
  inspect=subprocess.run(['docker','image','inspect',image],capture_output=True,text=True)
  if inspect.returncode:
   subprocess.run(['docker','build','--pull=false','--progress=plain','--target',target,'--label','io.iguana.fixture.recipe-sha256='+recipe,'-t',image,str(CONTEXT)],stdout=sys.stderr,stderr=sys.stderr,check=True)
   inspect=subprocess.run(['docker','image','inspect',image],capture_output=True,text=True,check=True)
  labels=json.loads(inspect.stdout)[0]['Config']['Labels']
  if labels.get('io.iguana.fixture.recipe-sha256')!=recipe or labels.get('org.opencontainers.image.revision')!=revision:raise RuntimeError('Fixture image identity does not match the reviewed recipe: '+image)
  version=subprocess.check_output(['docker','run','--rm','--network','none','--read-only',image,'--version'],text=True)
  if ('minio version' if target=='server' else 'mc version') not in version:raise RuntimeError('Fixture executable version probe failed')
  result[target]=image
 return result

if __name__=='__main__':print(json.dumps(ensure()),flush=True)
