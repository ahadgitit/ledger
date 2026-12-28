#!/bin/bash
# Builds the signed app and puts it in app/, which the web page publishes and the app looks at for updates.
# First raise versionCode and versionName in app/build.gradle.kts. Then: android/release.sh "What is new, in one line"
# Needs android/keystore.properties with the key every earlier version was signed with. Commit and push app/ to publish.
set -euo pipefail
cd "$(dirname "$0")"; notes="${1:?Say what is new}"
cert=4a873c9e2aba7abecce796561fdbe6dc498d9f3f
sdk="${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties)}"; tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
[ -f keystore.properties ] || { echo "keystore.properties is missing: without the key an update cannot install"; exit 1; }
${GRADLE:-./gradlew} -q :app:assembleRelease
apk=app/build/outputs/apk/release/app-release.apk
"$tools/apksigner" verify --print-certs "$apk" 2>/dev/null | grep -q "SHA-1 digest: $cert" || { echo "signed with another key: phones would refuse it"; exit 1; }
python3 - "$apk" "$notes" "$("$tools/aapt2" dump badging "$apk" | head -1)" <<'P'
import sys,re,json,hashlib,shutil,pathlib
apk,notes,b=sys.argv[1:]; code=int(re.search(r"versionCode='(\d+)'",b)[1]); name=re.search(r"versionName='([^']+)'",b)[1]
out=pathlib.Path('../app'); out.mkdir(exist_ok=True); j=out/'latest.json'
if j.exists() and json.loads(j.read_text())['code']>=code: sys.exit(f'version code {code} is already published: raise versionCode')
for f in out.glob('*.apk'): f.unlink()
d=pathlib.Path(apk).read_bytes(); file=f'Ledger-{name}.apk'; shutil.copyfile(apk,out/file)
j.write_text(json.dumps(dict(code=code,name=name,file=file,size=len(d),sha256=hashlib.sha256(d).hexdigest(),notes=notes),indent=1)+'\n'); print(j.read_text())
P
