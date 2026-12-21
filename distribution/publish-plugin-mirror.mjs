#!/usr/bin/env node
/** Verify the production signed plugin catalog, mirror every active JAR into private R2,
 * then publish the allowlist index last. Requires CLOUDFLARE_API_TOKEN and CLOUDFLARE_ACCOUNT_ID.
 *
 * Active artifacts whose mediaType is not application/java-archive (Python plugin bundles,
 * for example) stay out of the mirror because distribution/plugin-jars.mjs serves .jar names only.
 *
 * Pass --force to re-upload every active JAR even when already present on dl.turboism.dev.
 */
import {createHash,createPublicKey,verify as verifySignature} from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {mkdtempSync,rmSync,writeFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
const CATALOG='https://plugin.turboism.dev/api/v2/catalog.json';
const SIG=CATALOG+'.sig';
const MIRROR_ORIGIN='https://dl.turboism.dev/plugins';
const BUCKET='turboism-downloads';
const KEY_ID='turboism-official-v1';
const USER_AGENT='Turboism-Plugin-Mirror-Publisher/1';
const FETCH_TIMEOUT_MS=180000;
const PROBE_TIMEOUT_MS=15000;
const HTTP_OK=200;
const MAX_ARTIFACT_BYTES=16*1024*1024;
const PUBLIC_KEY=`-----BEGIN PUBLIC KEY-----\nMCowBQYDK2VwAyEAInBe/5VBI64eUXrBC+3Wzw6NppxshBXP+ItSwNhLjfM=\n-----END PUBLIC KEY-----\n`;
const SHA=/^[a-f0-9]{64}$/;
const NAME=/^[A-Za-z0-9][A-Za-z0-9._-]{0,127}\.jar$/;
const JAR_MEDIA_TYPE='application/java-archive';
const FORCE=process.argv.includes('--force');
const sha=b=>createHash('sha256').update(b).digest('hex');
async function bytes(url,max){const r=await fetch(url,{redirect:'follow',signal:AbortSignal.timeout(FETCH_TIMEOUT_MS),headers:{'User-Agent':USER_AGENT}});if(!r.ok)throw new Error(`${url}: HTTP ${r.status}`);const b=Buffer.from(await r.arrayBuffer());if(b.length>max)throw new Error(`${url}: too large`);return b;}
async function alreadyMirrored(a){
 if(FORCE)return false;
 try{
  const r=await fetch(`${MIRROR_ORIGIN}/${a.sha256}/${a.fileName}`,{method:'HEAD',redirect:'manual',signal:AbortSignal.timeout(PROBE_TIMEOUT_MS),headers:{'User-Agent':USER_AGENT}});
  if(r.status!==HTTP_OK)return false;
  const len=Number(r.headers.get('content-length'));
  return Number.isSafeInteger(len)&&len===a.size;
 }catch{return false;}
}
function put(key,file,type,cache){execFileSync('npx',['--yes','wrangler@4.127.0','r2','object','put',`${BUCKET}/${key}`,'--file',file,'--content-type',type,'--cache-control',cache,'--remote','--force'],{stdio:'inherit'});}
const root=mkdtempSync(join(tmpdir(),'turboism-plugin-mirror-'));
try{
 const catalogBytes=await bytes(CATALOG,1024*1024), envelopeBytes=await bytes(SIG,16384);
 const envelope=JSON.parse(envelopeBytes), catalog=JSON.parse(catalogBytes);
 if(envelope.format!=='turboism.plugin.catalog.signature'||envelope.algorithm!=='Ed25519'||envelope.keyId!==KEY_ID||envelope.catalogSha256!==sha(catalogBytes))throw new Error('invalid production signature envelope');
 if(!verifySignature(null,catalogBytes,createPublicKey(PUBLIC_KEY),Buffer.from(envelope.signature,'base64')))throw new Error('catalog Ed25519 signature failed');
 if(catalog.format!=='turboism.plugin.catalog'||catalog.schemaVersion!==2||!Number.isSafeInteger(catalog.catalogVersion)||!Array.isArray(catalog.plugins))throw new Error('invalid catalog');
 const byKey=new Map(),skippedMediaTypes=new Set();
 for(const plugin of catalog.plugins)for(const release of plugin.releases??[]){if(release.status!=='active')continue;const a=release.artifact??{};if(a.mediaType!==JAR_MEDIA_TYPE){skippedMediaTypes.add(String(a.mediaType));continue;}if(!SHA.test(a.sha256??'')||!NAME.test(a.fileName??'')||!Number.isSafeInteger(a.size)||a.size<1||a.size>MAX_ARTIFACT_BYTES||!SHA.test(a.descriptorSha256??''))throw new Error(`invalid artifact ${plugin.id} ${release.version}`);const x={pluginId:plugin.id,version:release.version,sha256:a.sha256,fileName:a.fileName,descriptorSha256:a.descriptorSha256,size:a.size,githubUrl:a.url};const k=a.sha256+'/'+a.fileName;if(byKey.has(k)&&JSON.stringify(byKey.get(k))!==JSON.stringify(x))throw new Error(`conflicting artifact ${k}`);byKey.set(k,x);}
 const artifacts=[...byKey.values()];
 let uploaded=0, skipped=0;
 for(let i=0;i<artifacts.length;i++){
  const a=artifacts[i];
  if(await alreadyMirrored(a)){skipped++;console.log(`[${i+1}/${artifacts.length}] skip (mirrored) ${a.pluginId} ${a.version}`);continue;}
  const b=await bytes(a.githubUrl,MAX_ARTIFACT_BYTES);
  if(b.length!==a.size||sha(b)!==a.sha256)throw new Error(`artifact mismatch ${a.pluginId} ${a.version}`);
  const file=join(root,a.fileName);
  writeFileSync(file,b);
  console.log(`[${i+1}/${artifacts.length}] upload ${a.pluginId} ${a.version}`);
  put(`plugins/objects/${a.sha256}/${a.fileName}`,file,'application/java-archive','public, max-age=31536000, immutable');
  uploaded++;
 }
 const index={schemaVersion:1,catalogVersion:catalog.catalogVersion,signedCatalogSha256:sha(catalogBytes),artifacts};
 const indexFile=join(root,'index-v1.json');
 writeFileSync(indexFile,JSON.stringify(index)+'\n');
 put('plugins/index-v1.json',indexFile,'application/json','no-store');
 console.log(`published catalog ${catalog.catalogVersion}, ${artifacts.length} artifacts (${uploaded} uploaded, ${skipped} unchanged)`);
 if(skippedMediaTypes.size)console.log(`skipped non-JAR catalog artifacts (${[...skippedMediaTypes].join(', ')}); the mirror gateway serves Java plugin archives only`);
}finally{rmSync(root,{recursive:true,force:true});}
