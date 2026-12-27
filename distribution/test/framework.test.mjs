import test from 'node:test';import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {mkdtempSync,readFileSync,readdirSync,rmSync} from 'node:fs';
import {DatabaseSync} from 'node:sqlite';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import worker from '../worker.mjs';
import {FrameworkAuthority,serveFramework,withIncremental} from '../framework.mjs';
const hash=x=>createHash('sha256').update(x).digest('hex');
const producedByKey=new Map();
/** Real output of the Python producer, signed with a disposable key. */
function producerOutput(options={}){
 const version=options.version??'0.68.0',channel=options.channel??'stable',buildNumber=options.buildNumber??50;
 const cacheKey=`${version}|${channel}|${buildNumber}`;
 if(producedByKey.has(cacheKey))return structuredClone(producedByKey.get(cacheKey));
 const directory=mkdtempSync(join(tmpdir(),'framework-api-'));
 try{
  execFileSync('python3',['-c','import sys; from pathlib import Path; from scripts.test.test_release_tooling import write_framework_java_fixture; write_framework_java_fixture(Path(sys.argv[1]), version=sys.argv[2], channel=sys.argv[3], build_number=int(sys.argv[4]))',directory,version,channel,String(buildNumber)],{cwd:new URL('../../',import.meta.url),stdio:'pipe'});
  const prefix='turboism-'+version,candidate=JSON.parse(readFileSync(join(directory,prefix+'-incremental.json'))),source=new Map();
  for(const [name,ref] of [['-manifest.json',candidate.manifest],['-manifest.json.sig',candidate.envelope]])source.set('documents/'+ref.sha256,readFileSync(join(directory,prefix+name)));
  for(const d of readdirSync(join(directory,'objects')))source.set(`objects/${d}/payload`,readFileSync(join(directory,'objects',d,'payload')));
  producedByKey.set(cacheKey,{candidate,source,keys:JSON.parse(readFileSync(join(directory,'public-keys.json')))});
 }finally{rmSync(directory,{recursive:true,force:true});}
 return structuredClone(producedByKey.get(cacheKey));
}
const toBytes=async body=>body instanceof Uint8Array?body:new Uint8Array(await new Response(body).arrayBuffer());
function bucket(){
 const objects=new Map();
 return {objects,
  async put(key,body,options={}){
   if(options.onlyIf?.etagDoesNotMatch==='*'&&objects.has(key))return null;
   const bytes=await toBytes(typeof body==='string'?new TextEncoder().encode(body):body),digest=hash(bytes);
   if(options.sha256&&options.sha256!==digest)throw new Error('R2 digest mismatch');
   objects.set(key,{bytes,checksums:{sha256:Uint8Array.from(Buffer.from(digest,'hex')).buffer}});return {key};
  },
  async head(key){const o=objects.get(key);return o&&{size:o.bytes.length,checksums:o.checksums};},
  async get(key,options){
   const o=objects.get(key);if(!o)return null;const r=options?.range,bytes=r?o.bytes.slice(r.offset,r.offset+r.length):o.bytes;
   return {size:o.bytes.length,body:new Response(bytes).body,arrayBuffer:async()=>bytes.slice().buffer};
  },
 };
}
function durableObject(env){
 const db=new DatabaseSync(':memory:'),storage={sql:{exec(query,...args){const rows=db.prepare(query).all(...args);return {toArray:()=>rows};}},
  transactionSync(fn){db.exec('SAVEPOINT t');try{const r=fn();db.exec('RELEASE t');return r;}catch(e){db.exec('ROLLBACK TO t');db.exec('RELEASE t');throw e;}}};
 const instance=new FrameworkAuthority({storage,blockConcurrencyWhile:fn=>fn()},env);
 return {db,idFromName:()=>'turboism',get:()=>({fetch:request=>instance.fetch(request)})};
}
function setup(options={}){
 const {candidate,source,keys}=producerOutput(options),r2=bucket();
 for(const [key,bytes] of source)r2.objects.set('framework-incoming/'+key,{bytes:new Uint8Array(bytes)});
 const env={DOWNLOADS:r2,FRAMEWORK_TRUSTED_KEYS:JSON.stringify(keys),FRAMEWORK_PUBLISHER_WORKFLOW:'framework-publish.yml'};
 env.FRAMEWORK=durableObject(env);
 const admit=(extra={})=>env.FRAMEWORK.get().fetch(new Request('https://framework.internal/admit',{method:'POST',body:JSON.stringify({candidate,expected:{identity:candidate.identity,keyId:'offline-test'},initialize:true,...extra})}));
 const get=(path,headers={},method='GET')=>serveFramework(new Request('https://api.turboism.dev'+path,{method,headers}),env);
 const release={schemaVersion:1,channel:candidate.identity.channel,status:'ready',release:{version:candidate.identity.version,buildNumber:candidate.identity.buildNumber,sourceRevision:candidate.identity.sourceRevision}};
 return {candidate,source,r2,env,admit,get,release};
}
const firstObject=x=>[...x.source.keys()].find(k=>k.startsWith('objects/'));
test('admission publishes verified resources that the public API serves byte-for-byte',async()=>{
 const x=setup();
 assert.equal((await x.get('/v1/framework/documents/'+x.candidate.manifest.sha256)).status,404,'nothing is public before admission');
 const result=await x.admit();assert.equal(result.status,200);assert.equal((await result.json()).id,x.candidate.manifest.sha256);
 for(const key of x.source.keys()){
  const response=await x.get('/v1/framework/'+key),expected=x.source.get(key);
  assert.equal(response.status,200,key);assert.equal(response.headers.get('Content-Length'),String(expected.length));assert.equal(response.headers.get('ETag'),`"${hash(expected)}"`);
  assert.equal(response.headers.get('Content-Encoding'),null);assert.equal(response.headers.get('Content-Type'),'application/octet-stream');assert.match(response.headers.get('Cache-Control'),/no-transform/);
  assert.deepEqual(Buffer.from(await response.arrayBuffer()),Buffer.from(expected));
 }
});
test('resources support HEAD, conditional requests, Range and If-Range without trusting stale validators',async()=>{
 const x=setup();await x.admit();const key=firstObject(x),path='/v1/framework/'+key,bytes=x.source.get(key),etag=`"${hash(bytes)}"`;
 const head=await x.get(path,{},'HEAD');assert.equal(head.status,200);assert.equal(head.headers.get('Content-Length'),String(bytes.length));assert.equal(await head.text(),'');
 assert.equal((await x.get(path,{'If-None-Match':etag})).status,304);
 const range=await x.get(path,{Range:'bytes=1-3','If-Range':etag});assert.equal(range.status,206);assert.equal(range.headers.get('Content-Range'),`bytes 1-3/${bytes.length}`);assert.deepEqual(Buffer.from(await range.arrayBuffer()),Buffer.from(bytes.slice(1,4)));
 const stale=await x.get(path,{Range:'bytes=1-3','If-Range':'"other"'});assert.equal(stale.status,200);assert.equal((await stale.arrayBuffer()).byteLength,bytes.length);
 const bad=await x.get(path,{Range:`bytes=${bytes.length}-`});assert.equal(bad.status,416);assert.equal(bad.headers.get('Content-Range'),`bytes */${bytes.length}`);
});
test('only registered resources are public: staged and unknown keys, errors never look like success',async()=>{
 const x=setup();await x.admit();
 assert.equal((await x.get('/v1/framework/objects/'+'0'.repeat(64)+'/payload')).status,404);
 x.r2.objects.set('framework-incoming/documents/'+'1'.repeat(64),{bytes:new Uint8Array([1])});
 const unknown=await x.get('/v1/framework/documents/'+'1'.repeat(64));assert.equal(unknown.status,404);assert.match(unknown.headers.get('Content-Type'),/json/);assert.equal(unknown.headers.get('Cache-Control'),'no-store');
 const key=firstObject(x);x.r2.objects.get('framework/'+key).bytes=new Uint8Array([1,2,3]); // storage corruption must not be served
 assert.equal((await x.get('/v1/framework/'+key)).status,503);
});
test('tampered staging, wrong keys and bad identity are rejected before anything is registered',async()=>{
 const tamper=setup();tamper.r2.objects.set('framework-incoming/'+firstObject(tamper),{bytes:new Uint8Array([9,9,9])});
 const rejected=await tamper.admit();assert.equal(rejected.status,422);
 assert.equal([...tamper.r2.objects.keys()].filter(k=>k.startsWith('framework/')).length,0);
 assert.equal((await tamper.get('/v1/framework/documents/'+tamper.candidate.manifest.sha256)).status,404);
 assert.equal((await withIncremental(tamper.release,tamper.env)).release.incremental,undefined);
 const missing=setup();missing.r2.objects.delete('framework-incoming/'+firstObject(missing));assert.equal((await missing.admit()).status,422);
 const key=setup();key.env.FRAMEWORK_TRUSTED_KEYS='{}';assert.equal((await key.admit()).status,503);
 const identity=setup();identity.candidate.identity.sourceRevision='f'.repeat(40);assert.equal((await identity.admit()).status,422);
 const implicit=setup();assert.equal((await implicit.admit({initialize:false})).status,422,'an empty channel needs explicit initialization');
});
test('channel documents project older admitted versions but never the current or withdrawn release',async()=>{
 const x=setup();await x.admit();
 const older={...x.candidate,identity:{...x.candidate.identity,version:'0.67.0',buildNumber:x.candidate.identity.buildNumber-1}};
 const olderId='a'.repeat(64);
 x.env.FRAMEWORK.db.prepare('INSERT INTO framework_releases (id,version,build_number,channel,candidate) VALUES (?,?,?,?,?)')
  .run(olderId,older.identity.version,older.identity.buildNumber,older.identity.channel,JSON.stringify(older));
 const projected=await withIncremental(x.release,x.env);
 assert.equal(projected.release.incremental.descriptor.identity.version,x.candidate.identity.version,'the latest remains release.incremental');
 assert.deepEqual(projected.versions,[{version:'0.67.0',buildNumber:older.identity.buildNumber,sourceRevision:older.identity.sourceRevision,manifest:older.manifest,envelope:older.envelope,objectsSha256:older.objectsSha256}]);
 const versions=await x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/versions?channel=stable'));
 assert.deepEqual((await versions.json()).candidates.map(value=>value.identity.version),['0.68.0','0.67.0']);
 assert.equal((await x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/versions?channel=unknown'))).status,400);
 await x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',{method:'POST',body:JSON.stringify({id:olderId})}));
 assert.equal((await withIncremental(x.release,x.env)).versions,undefined,'withdrawn versions disappear from the public document');
});
test('release.incremental is projected only for an identical, admitted, unwithdrawn release',async()=>{
 const x=setup();assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined);
 const {id}=await (await x.admit()).json();
 const projected=await withIncremental(x.release,x.env);
 assert.deepEqual(projected.release.incremental,{source:{origin:'https://api.turboism.dev',redirects:'reject'},descriptor:x.candidate});
 assert.deepEqual({...projected.release,incremental:undefined},{...x.release.release,incremental:undefined},'existing release fields are preserved');
 for(const change of [{buildNumber:x.release.release.buildNumber+1},{sourceRevision:'e'.repeat(40)},{version:'9.9.9'}])
  assert.equal((await withIncremental({...x.release,release:{...x.release.release,...change}},x.env)).release.incremental,undefined);
 assert.equal((await withIncremental({...x.release,channel:'beta'},x.env)).release.incremental,undefined);
 assert.equal((await withIncremental({...x.release,release:{...x.release.release,buildNumber:null}},x.env)).release.incremental,undefined);
 const withdrawn=await x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',{method:'POST',body:JSON.stringify({id})}));assert.equal((await withdrawn.json()).matched,true);
 assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined,'withdrawn release stops being recommended');
 assert.equal((await withIncremental(x.release,{...x.env,FRAMEWORK:{idFromName:x.env.FRAMEWORK.idFromName,get:()=>({fetch:async()=>{throw new Error('down');}})}})).release.incremental,undefined,'authority failure falls back to the full installer');
});
test('re-admitting the same release is idempotent and cannot replace published bytes',async()=>{
 const x=setup();await x.admit();const before=new Map([...x.r2.objects].filter(([k])=>k.startsWith('framework/')));
 assert.equal((await x.admit({initialize:false})).status,200);
 for(const [k,v] of before)assert.equal(x.r2.objects.get(k).bytes,v.bytes);
 const other=setup();other.candidate.identity.buildNumber+=1;assert.equal((await other.admit()).status,422);
});
test('publisher endpoints stay closed without the dedicated workflow and a valid GitHub identity',async()=>{
 const x=setup();const call=(env,path='/v1/framework/admit',headers={})=>worker.fetch(new Request('https://api.turboism.dev'+path,{method:'POST',headers,body:'{}'}),env);
 assert.equal((await call({...x.env,FRAMEWORK_PUBLISHER_WORKFLOW:''})).status,503);
 assert.equal((await call({...x.env,FRAMEWORK_PUBLISHER_WORKFLOW:'notify-release-api.yml'})).status,503);
 assert.equal((await call({...x.env,FRAMEWORK_NIGHTLY_PUBLISHER_WORKFLOW:'notify-release-api.yml'})).status,503);
 assert.equal((await call({...x.env,FRAMEWORK_NIGHTLY_PUBLISHER_WORKFLOW:'../release.yml'})).status,503);
 assert.equal((await call(x.env)).status,401);assert.equal((await call(x.env,'/v1/framework/withdraw',{Authorization:'Bearer a.b.c'})).status,401);
 const served=await worker.fetch(new Request('https://api.turboism.dev/v1/framework/documents/'+x.candidate.manifest.sha256),x.env);assert.equal(served.status,404);
 assert.equal((await worker.fetch(new Request('https://api.turboism.dev/v1/framework/documents/xyz'),x.env)).status,404);
});
import {verifyPublic,publishCandidate,withdrawCandidate,stageObjects} from '../publish-framework.mjs';
test('public preflight proves exact bytes through the Worker and rejects redirects or altered content',async()=>{
 const x=setup();await x.admit();const expected=new Map(x.source);
 const viaWorker=(url,init)=>worker.fetch(new Request(url,init),x.env);
 assert.deepEqual(await verifyPublic(x.candidate,expected,viaWorker),x.candidate.identity);
 const key=firstObject(x),changed=new Map(expected);changed.set(key,Buffer.from('other'));
 await assert.rejects(()=>verifyPublic(x.candidate,changed,viaWorker),/content mismatch/);
 await assert.rejects(()=>verifyPublic(x.candidate,expected,async()=>new Response(null,{status:302,headers:{Location:'https://example.invalid'}})),/HTTP 302/);
});
test('public preflight failure rolls back admission so release.incremental is not projected while full package path remains intact',async()=>{
 const x=setup();
 const fullAssets=[
  {name:'TurboismInstaller-0.68.0.exe',key:'files/'+'a'.repeat(64)+'/TurboismInstaller-0.68.0.exe',sha256:'a'.repeat(64),sources:[{id:'official',url:'https://api.turboism.dev/files/...'}]},
  {name:'turboism-0.68.0.zip',key:'files/'+'b'.repeat(64)+'/turboism-0.68.0.zip',sha256:'b'.repeat(64),sources:[{id:'official',url:'https://api.turboism.dev/files/...'}]},
 ];
 x.release.release.assets=fullAssets;
 const fetcher=async(url,init={})=>{
  const parsed=new URL(url);
  if(parsed.pathname==='/v1/framework/admit')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/admit',init));
  if(parsed.pathname==='/v1/framework/withdraw')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',init));
  return worker.fetch(new Request(url,init),x.env);
 };
 const expected=new Map(x.source);
 expected.set(firstObject(x),Buffer.from('corrupted payload for preflight failure test'));

 await assert.rejects(
  ()=>publishCandidate({candidate:x.candidate,expected,keyId:'offline-test',initialize:true,token:'test-token',fetcher}),
  err=>{
   assert.match(err.message,/Public preflight failed: Public objects\/.*\/payload: content mismatch; candidate .* withdrawn/);
   assert.equal(err.withdrawn,true);
   assert.equal(err.id,x.candidate.manifest.sha256);
   return true;
  }
 );

 const projected=await withIncremental(x.release,x.env);
 assert.equal(projected.release.incremental,undefined,'release.incremental must not be projected after preflight failure');
 assert.equal(projected.status,'ready');
 assert.equal(projected.channel,x.release.channel);
 assert.equal(projected.release.version,x.release.release.version);
 assert.equal(projected.release.buildNumber,x.release.release.buildNumber);
 assert.equal(projected.release.sourceRevision,x.release.release.sourceRevision);
 assert.deepEqual(projected.release.assets,fullAssets,'full package assets must remain intact');
});
test('public preflight failure clearly reports when rollback withdrawal also fails',async()=>{
 const x=setup();
 const fetcher=async(url,init={})=>{
  const parsed=new URL(url);
  if(parsed.pathname==='/v1/framework/admit')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/admit',init));
  if(parsed.pathname==='/v1/framework/withdraw')return new Response(JSON.stringify({error:{code:'INTERNAL_ERROR',message:'Storage unreachable'}}),{status:500,headers:{'Content-Type':'application/json'}});
  return worker.fetch(new Request(url,init),x.env);
 };
 const expected=new Map(x.source);
 expected.set(firstObject(x),Buffer.from('bad bytes'));

 await assert.rejects(
  ()=>publishCandidate({candidate:x.candidate,expected,keyId:'offline-test',initialize:true,token:'test-token',fetcher}),
  err=>{
   assert.match(err.message,/Public preflight failed: Public objects\/.*\/payload: content mismatch/);
   assert.match(err.message,/rollback withdrawal failed: Withdrawal failed \(HTTP 500\)/);
   assert.ok(err.cause?.preflightError,'preserves preflightError cause');
   assert.ok(err.cause?.withdrawError,'preserves withdrawError cause');
   return true;
  }
 );
});
test('withdrawCandidate rejects when endpoint returns non-200 or unmatched release',async()=>{
 await assert.rejects(
  ()=>withdrawCandidate({id:'a'.repeat(64),token:'tok',fetcher:async()=>new Response('{"status":"withdrawn","matched":false}',{status:200,headers:{'Content-Type':'application/json'}})}),
  /Withdrawal failed/
 );
 await assert.rejects(
  ()=>withdrawCandidate({id:'a'.repeat(64),token:'tok',fetcher:async()=>new Response('Gateway error',{status:502})}),
  /HTTP 502/
 );
});
test('publishCandidate successfully admits, verifies, and advertises release.incremental on success path',async()=>{
 const x=setup();
 const fetcher=async(url,init={})=>{
  const parsed=new URL(url);
  if(parsed.pathname==='/v1/framework/admit')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/admit',init));
  if(parsed.pathname==='/v1/framework/withdraw')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',init));
  return worker.fetch(new Request(url,init),x.env);
 };
 const res=await publishCandidate({candidate:x.candidate,expected:new Map(x.source),keyId:'offline-test',initialize:true,token:'test-token',fetcher});
 assert.equal(res.status,'published');
 assert.equal(res.id,x.candidate.manifest.sha256);
 assert.deepEqual(res.identity,x.candidate.identity);
 const projected=await withIncremental(x.release,x.env);
 assert.deepEqual(projected.release.incremental,{source:{origin:'https://api.turboism.dev',redirects:'reject'},descriptor:x.candidate});
});
test('retry of candidate re-activates advertising only with explicit reactivate after preflight succeeds',async()=>{
 const x=setup();
 const fetcher=async(url,init={})=>{
  const parsed=new URL(url);
  if(parsed.pathname==='/v1/framework/admit')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/admit',init));
  if(parsed.pathname==='/v1/framework/withdraw')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',init));
  return worker.fetch(new Request(url,init),x.env);
 };
 const badExpected=new Map(x.source);
 badExpected.set(firstObject(x),Buffer.from('bad'));
 await assert.rejects(()=>publishCandidate({candidate:x.candidate,expected:badExpected,keyId:'offline-test',initialize:true,token:'t',fetcher}));
 assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined);

 await assert.rejects(
  ()=>publishCandidate({candidate:x.candidate,expected:new Map(x.source),keyId:'offline-test',initialize:true,token:'t',fetcher}),
  /Admission failed \(HTTP 409\): .*REACTIVATION_REQUIRED/
 );
 assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined,'retry without reactivate retains withdrawn status');

 const ok=await publishCandidate({candidate:x.candidate,expected:new Map(x.source),keyId:'offline-test',initialize:true,reactivate:true,token:'t',fetcher});
 assert.equal(ok.status,'published');
 assert.deepEqual((await withIncremental(x.release,x.env)).release.incremental,{source:{origin:'https://api.turboism.dev',redirects:'reject'},descriptor:x.candidate});
});
test('manual withdrawal is preserved across ordinary admission retry and only restored with explicit reactivate',async()=>{
 const x=setup();
 const {id}=await (await x.admit()).json();
 assert.ok((await withIncremental(x.release,x.env)).release.incremental);

 const withdrawn=await x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',{method:'POST',body:JSON.stringify({id})}));
 assert.equal((await withdrawn.json()).matched,true);
 assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined);

 const normalRetry=await x.admit({initialize:false});
 assert.equal(normalRetry.status,409);
 assert.equal((await normalRetry.json()).error.code,'REACTIVATION_REQUIRED');
 assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined,'ordinary admit retry does not un-withdraw');

 const reactivated=await x.admit({initialize:false,reactivate:true});
 assert.equal(reactivated.status,200);
 assert.ok((await withIncremental(x.release,x.env)).release.incremental,'explicit reactivate restores release.incremental');
});
test('publishCandidate rejects non-JSON or mismatched admission receipt without running preflight or withdrawing',async()=>{
 const x=setup();
 let preflightCalled=false,withdrawCalled=false;
 const dummyVerifier=async()=>{preflightCalled=true;};

 await assert.rejects(
  ()=>publishCandidate({
   candidate:x.candidate,
   expected:new Map(x.source),
   keyId:'offline-test',
   token:'t',
   fetcher:async()=>new Response('<!DOCTYPE html><html>Server Error</html>',{status:200}),
   verifier:dummyVerifier
  }),
  /Invalid admission receipt/
 );
 assert.equal(preflightCalled,false);

 await assert.rejects(
  ()=>publishCandidate({
   candidate:x.candidate,
   expected:new Map(x.source),
   keyId:'offline-test',
   token:'t',
   fetcher:async(url)=>{
    const parsed=new URL(url);
    if(parsed.pathname==='/v1/framework/withdraw')withdrawCalled=true;
    return new Response(JSON.stringify({status:'admitted',id:'f'.repeat(64),identity:x.candidate.identity}),{status:200});
   },
   verifier:dummyVerifier
  }),
  /Invalid admission receipt/
 );
 assert.equal(preflightCalled,false);
 assert.equal(withdrawCalled,false,'must not withdraw on invalid receipt');

 await assert.rejects(
  ()=>publishCandidate({
   candidate:x.candidate,
   expected:new Map(x.source),
   keyId:'offline-test',
   token:'t',
   fetcher:async()=>new Response(JSON.stringify({status:'admitted',id:x.candidate.manifest.sha256,identity:{...x.candidate.identity,buildNumber:999999}}),{status:200}),
   verifier:dummyVerifier
  }),
  /Invalid admission receipt/
 );
 assert.equal(preflightCalled,false);
});
test('stageObjects uploads concurrently via Cloudflare R2 REST with retries and preserves literal slashes',async()=>{
 const x=setup(),seen=new Map();
 let failOnce=true;
 const fetcher=async(url,init)=>{
  assert.equal(init.method,'PUT');
  assert.equal(init.headers.Authorization,'Bearer tok-123');
  assert.doesNotMatch(url,/%2F/i,'object key slashes must remain literal');
  if(failOnce&&url.includes('/objects/')){
   failOnce=false;
   return new Response('temporary',{status:503});
  }
  seen.set(new URL(url).pathname,new Uint8Array(init.body));
  return new Response(JSON.stringify({success:true}),{status:200});
 };
 await stageObjects('/unused','turboism-0.68.0',x.candidate,x.source,{
  fetcher,
  env:{CLOUDFLARE_ACCOUNT_ID:'acc-1',CLOUDFLARE_API_TOKEN:'tok-123'}
 });
 assert.equal(seen.size,x.source.size);
 for(const [key,bytes] of x.source){
  assert.deepEqual(seen.get(`/client/v4/accounts/acc-1/r2/buckets/turboism-downloads/objects/framework-incoming/${key}`),bytes);
 }
 await assert.rejects(
  ()=>stageObjects('/unused','turboism-0.68.0',x.candidate,new Map([['documents/'+x.candidate.manifest.sha256,new Uint8Array([1])]]),{
   fetcher:async()=>new Response(JSON.stringify({success:false}),{status:200}),
   env:{CLOUDFLARE_ACCOUNT_ID:'acc-1',CLOUDFLARE_API_TOKEN:'tok-123'}
  }),
  /R2 upload failed/
 );
});
test('admission reuses verified immutable FINAL objects even when INCOMING omits unchanged blobs',async()=>{
 const x=setup();
 await x.admit();
 const key=firstObject(x);
 x.r2.objects.delete('framework-incoming/'+key);
 const retry=await x.admit({initialize:false});
 assert.equal(retry.status,200);
});
test('withdrawCandidate unadvertises an admitted release so the release document stops projecting it',async()=>{
 const x=setup();
 const fetcher=async(url,init={})=>{
  const parsed=new URL(url);
  if(parsed.pathname==='/v1/framework/admit')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/admit',init));
  if(parsed.pathname==='/v1/framework/withdraw')return x.env.FRAMEWORK.get().fetch(new Request('https://framework.internal/withdraw',init));
  return worker.fetch(new Request(url,init),x.env);
 };
 const expected=new Map(x.source);
 const published=await publishCandidate({candidate:x.candidate,expected,keyId:'offline-test',initialize:true,token:'test-token',fetcher});
 assert.ok((await withIncremental(x.release,x.env)).release.incremental,'admitted release is projected');

 // A refused GitHub promotion withdraws the release so no client observes a half-published state.
 const withdrawn=await withdrawCandidate({id:published.id,token:'test-token',fetcher});
 assert.equal(withdrawn.matched,true);
 assert.equal((await withIncremental(x.release,x.env)).release.incremental,undefined,'withdrawn release is no longer projected');
 assert.equal(x.release.status,'ready','full package path still serves the release');
});
test('nightly publisher OIDC is scoped strictly to nightly channel and rejects spoofed headers or non-nightly actions',async t=>{
 const oidcKeys=await crypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['sign','verify']);
 const oidcJwk={...await crypto.subtle.exportKey('jwk',oidcKeys.publicKey),kid:'nightly-oidc-test-key'};
 const encode=value=>Buffer.from(JSON.stringify(value)).toString('base64url');
 const signOidc=async claims=>{
  const now=Math.floor(Date.now()/1000);
  const payload={iss:'https://token.actions.githubusercontent.com',aud:'https://api.turboism.dev',repository:'turboism/Turboism',repository_id:'1291982209',ref:'refs/heads/main',environment:'production-release',iat:now,exp:now+300,...claims};
  const input=encode({alg:'RS256',kid:oidcJwk.kid})+'.'+encode(payload);
  const sig=await crypto.subtle.sign('RSASSA-PKCS1-v1_5',oidcKeys.privateKey,new TextEncoder().encode(input));
  return input+'.'+Buffer.from(sig).toString('base64url');
 };
 t.mock.method(globalThis,'fetch',async url=>{
  if(url==='https://token.actions.githubusercontent.com/.well-known/jwks'){
   return new Response(JSON.stringify({keys:[oidcJwk]}),{headers:{'Content-Type':'application/json'}});
  }
  throw new Error('Unexpected fetch: '+url);
 });

 const stableFixture=producerOutput({version:'0.68.0',channel:'stable',buildNumber:50});
 const nightlyFixture=producerOutput({version:'0.68.1-0.nightly.51',channel:'nightly',buildNumber:51});
 const r2=bucket();
 for(const [key,bytes] of stableFixture.source)r2.objects.set('framework-incoming/'+key,{bytes:new Uint8Array(bytes)});
 for(const [key,bytes] of nightlyFixture.source)r2.objects.set('framework-incoming/'+key,{bytes:new Uint8Array(bytes)});
 const combinedKeys={...stableFixture.keys,...nightlyFixture.keys};
 // Separate key IDs so both fixtures validate against one trusted key map.
 const nightlyKeyId='offline-nightly';
 combinedKeys[nightlyKeyId]=nightlyFixture.keys['offline-test'];
 const env={
  DOWNLOADS:r2,
  FRAMEWORK_TRUSTED_KEYS:JSON.stringify(stableFixture.keys),
  FRAMEWORK_PUBLISHER_WORKFLOW:'release-github-only.yml',
  FRAMEWORK_PUBLISHER_ENVIRONMENT:'production-release',
  FRAMEWORK_NIGHTLY_PUBLISHER_WORKFLOW:'release.yml',
 };
 env.FRAMEWORK=durableObject(env);

 const nightlyScheduleToken=await signOidc({event_name:'schedule',workflow_ref:'turboism/Turboism/.github/workflows/release.yml@refs/heads/main'});
 const primaryDispatchToken=await signOidc({event_name:'workflow_dispatch',workflow_ref:'turboism/Turboism/.github/workflows/release-github-only.yml@refs/heads/main'});
 const primaryScheduleToken=await signOidc({event_name:'schedule',workflow_ref:'turboism/Turboism/.github/workflows/release-github-only.yml@refs/heads/main'});
 const wrongEnvNightlyToken=await signOidc({event_name:'schedule',environment:'other',workflow_ref:'turboism/Turboism/.github/workflows/release.yml@refs/heads/main'});
 const tagRefNightlyToken=await signOidc({event_name:'schedule',ref:'refs/tags/v0.68.1',workflow_ref:'turboism/Turboism/.github/workflows/release.yml@refs/tags/v0.68.1'});

 const call=(path,token,body,extraHeaders={})=>worker.fetch(new Request('https://api.turboism.dev'+path,{
  method:'POST',
  headers:{Authorization:'Bearer '+token,'Content-Type':'application/json',...extraHeaders},
  body:JSON.stringify(body),
 }),env);

 // Primary publisher still rejects schedule; wrong env or tag ref on nightly rejects with 401.
 assert.equal((await call('/v1/framework/admit',primaryScheduleToken,{candidate:stableFixture.candidate,expected:{identity:stableFixture.candidate.identity,keyId:'offline-test'},initialize:true})).status,401);
 assert.equal((await call('/v1/framework/admit',wrongEnvNightlyToken,{candidate:nightlyFixture.candidate,expected:{identity:nightlyFixture.candidate.identity,keyId:'offline-test'},initialize:true})).status,401);
 assert.equal((await call('/v1/framework/admit',tagRefNightlyToken,{candidate:nightlyFixture.candidate,expected:{identity:nightlyFixture.candidate.identity,keyId:'offline-test'},initialize:true})).status,401);

 // Nightly publisher cannot admit stable even if it spoofs X-Turboism-Allowed-Channels.
 const forbiddenStable=await call(
  '/v1/framework/admit',
  nightlyScheduleToken,
  {candidate:stableFixture.candidate,expected:{identity:stableFixture.candidate.identity,keyId:'offline-test'},initialize:true},
  {'X-Turboism-Allowed-Channels':'stable,beta,nightly'},
 );
 assert.equal(forbiddenStable.status,403);
 assert.equal((await forbiddenStable.json()).error.code,'CHANNEL_FORBIDDEN');

 // Primary publisher admits stable; nightly publisher cannot withdraw stable.
 const admittedStable=await call('/v1/framework/admit',primaryDispatchToken,{candidate:stableFixture.candidate,expected:{identity:stableFixture.candidate.identity,keyId:'offline-test'},initialize:true});
 assert.equal(admittedStable.status,200);
 const stableId=(await admittedStable.json()).id;
 const forbiddenWithdraw=await call('/v1/framework/withdraw',nightlyScheduleToken,{id:stableId},{'X-Turboism-Allowed-Channels':'stable,beta,nightly'});
 assert.equal(forbiddenWithdraw.status,403);
 assert.equal((await forbiddenWithdraw.json()).error.code,'CHANNEL_FORBIDDEN');

 // Switch trusted keys to match nightly fixture key, then verify nightly admit, projection, and withdraw.
 env.FRAMEWORK_TRUSTED_KEYS=JSON.stringify(nightlyFixture.keys);
 const admittedNightly=await call('/v1/framework/admit',nightlyScheduleToken,{candidate:nightlyFixture.candidate,expected:{identity:nightlyFixture.candidate.identity,keyId:'offline-test'},initialize:true});
 assert.equal(admittedNightly.status,200);
 const nightlyId=(await admittedNightly.json()).id;
 const nightlyDoc={schemaVersion:1,channel:'nightly',status:'ready',release:{version:nightlyFixture.candidate.identity.version,buildNumber:nightlyFixture.candidate.identity.buildNumber,sourceRevision:nightlyFixture.candidate.identity.sourceRevision}};
 assert.deepEqual((await withIncremental(nightlyDoc,env)).release.incremental,{source:{origin:'https://api.turboism.dev',redirects:'reject'},descriptor:nightlyFixture.candidate});

 const withdrawnNightly=await call('/v1/framework/withdraw',nightlyScheduleToken,{id:nightlyId});
 assert.equal(withdrawnNightly.status,200);
 assert.equal((await withdrawnNightly.json()).matched,true);
 assert.equal((await withIncremental(nightlyDoc,env)).release.incremental,undefined);
});
