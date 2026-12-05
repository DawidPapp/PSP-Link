"""Publish the current build from GitHub Actions after successful tests.
Creates a draft first; makes it public only after both assets are uploaded.
"""
import json, os, urllib.request, urllib.error
from pathlib import Path
root=Path(__file__).resolve().parents[1]
version=(root/'release/psplink-update.txt').read_text().splitlines()[1]
repo=os.environ['GITHUB_REPOSITORY']
api=os.environ.get('GITHUB_API_URL','https://api.github.com')+'/repos/'+repo
headers={'Authorization':'Bearer '+os.environ['GH_TOKEN'],'Accept':'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28','User-Agent':'PSP-Link-release'}
def request(url,method='GET',body=None,content_type='application/json'):
    if isinstance(body,dict): body=json.dumps(body).encode()
    req=urllib.request.Request(url,data=body,method=method,headers={**headers,'Content-Type':content_type})
    with urllib.request.urlopen(req,timeout=120) as response:
        data=response.read()
        return json.loads(data) if data else None

try:
    existing=request(api+'/releases/tags/v'+version)
except urllib.error.HTTPError as e:
    if e.code!=404: raise
else:
    if existing.get('draft'): raise SystemExit('An unfinished draft exists; inspect it before retrying.')
    print('Version already published; leaving existing release unchanged:',existing['html_url'])
    raise SystemExit(0)
release=request(api+'/releases','POST',{
    'tag_name':'v'+version,'target_commitish':os.environ['GITHUB_SHA'],
    'name':'PSP Link '+version,'draft':True,'prerelease':False,
    'body':f'PSP Link {version}: instalowanie aplikacji z ZIP-ów przez Androida, z zachowaniem plików i podfolderów. Pobierz EBOOT.PBP oraz PSP-Link.apk.\n\nLimit paczki: 128 MiB po rozpakowaniu (wraz z metadanymi), 32 MiB na plik i 2048 pozycji. Obsługiwany jest jeden EBOOT.PBP w paczce. Nie nadpisuje istniejących folderów.\n\nAPK ma nowy klucz podpisu: jeśli Android nie pozwoli zaktualizować starej aplikacji, odinstaluj ją i zainstaluj tę wersję. Utracisz zapisany adres połączenia, pliki na PSP pozostaną.\n\nKompilacja i testy komputerowe są wykonywane przed publikacją. ZIP-y oraz aktualizator wymagają sprawdzenia na prawdziwym PSP. Plik psplink-update.txt jest dla aktualizatora. Fabryczne repozytorium: DawidPapp/PSP-Link.'})

upload=release['upload_url'].split('{',1)[0]
for name in ['EBOOT.PBP','psplink-update.txt','PSP-Link.apk']:
    request(upload+'?name='+name,'POST',(root/'release'/name).read_bytes(),'application/octet-stream')
result=request(api+'/releases/'+str(release['id']),'PATCH',{'draft':False,'make_latest':'true'})
print('Published:',result['html_url'])
