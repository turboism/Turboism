import test from 'node:test';
import assert from 'node:assert/strict';
import edge from '../download-edge/worker.mjs';
import {handlePluginJarGateway,lookupPluginJar,MAX_ARTIFACT_BYTES,PLUGIN_INDEX_KEY} from '../plugin-jars.mjs';
import {MAX_ARTIFACT_BYTES as MIRROR_MAX_ARTIFACT_BYTES,selectMirrorArtifacts} from '../publish-plugin-mirror.mjs';

const sha='a'.repeat(64),filename='acp-0.68.0.jar',size=16;
const pluginId='dev.turboism.plugin.acp',version='0.68.0';
const asset={pluginId,version,sha256:sha,fileName:filename,size};
const index={schemaVersion:1,catalogVersion:15,signedCatalogSha256:'b'.repeat(64),artifacts:[asset]};
const key='plugins/objects/'+sha+'/'+filename;
const gatewayUrl='https://api.turboism.dev/v1/plugins/artifacts/'+sha+'/'+filename;
const cdnUrl='https://dl.turboism.dev/plugins/'+sha+'/'+filename;
const bytes=Uint8Array.from(Array.from({length:size},(_,i)=>i));

function fixture({enabled=true,inventory=index,stored=true}={}){
 const calls=[];
 const bucket={
  async get(k,options){
   calls.push(['get',k,options]);
   if(k===PLUGIN_INDEX_KEY){if(!inventory)return null;
    const value=JSON.stringify(inventory);
    return {size:new TextEncoder().encode(value).length,text:async()=>value};
   }
   if(k!==key||!stored)return null;
   const range=options?.range;
   return {size,body:range?bytes.slice(range.offset,range.offset+range.length):bytes};
  },
  async head(k){calls.push(['head',k]);return k===key&&stored?{size}:null;}
 };
 return{DOWNLOADS:bucket,PLUGIN_JAR_MIRROR_ENABLED:enabled?'true':'false',calls};
}

test('client-compatible API URL redirects only allowlisted immutable JAR',async()=>{
 const env=fixture();
 const response=await handlePluginJarGateway(new Request(gatewayUrl),env);
 assert.equal(response.status,302);
 assert.equal(response.headers.get('location'),cdnUrl);
 assert.equal(response.headers.get('cache-control'),'private, no-store');
 assert.equal((await handlePluginJarGateway(new Request(gatewayUrl+'?token=1'),env)).status,404);
 assert.equal((await handlePluginJarGateway(new Request(gatewayUrl,{method:'POST'}),env)).status,405);
 assert.equal((await handlePluginJarGateway(new Request(gatewayUrl),fixture({enabled:false}))).status,404);
 assert.equal((await handlePluginJarGateway(new Request(gatewayUrl),fixture({stored:false}))).status,503);
 assert.equal((await handlePluginJarGateway(new Request(gatewayUrl.replace(sha,'c'.repeat(64))),env)).status,404);
});

test('independent CDN serves correct bytes, range, conditional and HEAD',async()=>{
 const env=fixture();
 const full=await edge.fetch(new Request(cdnUrl),env);
 assert.equal(full.status,200);
 assert.equal(full.headers.get('content-type'),'application/java-archive');
 assert.equal(full.headers.get('content-length'),String(size));
 assert.equal(full.headers.get('etag'),'"'+sha+'"');
 assert.equal(full.headers.get('cache-tag'),'turboism-plugin-'+sha);
 assert.equal(full.headers.get('cache-control'),'public, max-age=0, s-maxage=60, must-revalidate');
 assert.deepEqual([...new Uint8Array(await full.arrayBuffer())],[...bytes]);
 const partial=await edge.fetch(new Request(cdnUrl,{headers:{Range:'bytes=2-4'}}),env);
 assert.equal(partial.status,206);
 assert.equal(partial.headers.get('content-range'),'bytes 2-4/'+size);
 assert.equal(partial.headers.get('content-length'),'3');
 assert.deepEqual([...new Uint8Array(await partial.arrayBuffer())],[2,3,4]);
 const ifRange=await edge.fetch(new Request(cdnUrl,{headers:{Range:'bytes=2-4','If-Range':'"mismatch"'}}),env);
 assert.equal(ifRange.status,200);
 assert.equal((await ifRange.arrayBuffer()).byteLength,size);
 const head=await edge.fetch(new Request(cdnUrl,{method:'HEAD'}),env);
 assert.equal(head.status,200);
 assert.equal(head.headers.get('content-length'),String(size));
 const notModified=await edge.fetch(new Request(cdnUrl,{headers:{'If-None-Match':'"'+sha+'"'}}),env);
 assert.equal(notModified.status,304);
 assert.equal(notModified.headers.get('content-length'),null);
 const invalid=await edge.fetch(new Request(cdnUrl,{headers:{Range:'bytes=100-101'}}),env);
 assert.equal(invalid.status,416);
 assert.equal(invalid.headers.get('content-range'),'bytes */'+size);
 assert.equal(invalid.headers.get('cache-control'),'no-store');
 assert.equal((await edge.fetch(new Request(cdnUrl,{method:'OPTIONS'}),env)).status,204);
});

test('unknown, withdrawn, tampered and disabled routes fail closed',async()=>{
 const disabled=fixture({enabled:false});
 assert.equal((await edge.fetch(new Request(cdnUrl),disabled)).status,404);
 assert.equal((await edge.fetch(new Request(cdnUrl+'?cachebust=1'),fixture())).status,404);
 assert.equal((await edge.fetch(new Request('https://dl.turboism.dev/plugins/'+sha+'/evil.jar'),fixture())).status,404);
 assert.equal((await edge.fetch(new Request(cdnUrl),fixture({inventory:{...index,artifacts:[]}}))).status,404);
 assert.equal((await edge.fetch(new Request(cdnUrl),fixture({inventory:{...index,signedCatalogSha256:'bad'}}))).status,503);
 assert.equal((await edge.fetch(new Request(cdnUrl),fixture({stored:false}))).status,503);
 assert.equal((await edge.fetch(new Request(cdnUrl,{method:'POST'}),fixture())).status,405);
 assert.equal(await lookupPluginJar(null,sha,filename),null);
});

test('gateway and CDN serve allowlisted Python .zip artifacts with application/zip Content-Type',async()=>{
 const zipSha='d'.repeat(64),zipName='py-demo-1.0.0.zip',zipSize=12;
 const zipKey='plugins/objects/'+zipSha+'/'+zipName;
 const zipBytes=Uint8Array.from(Array.from({length:zipSize},(_,i)=>i+1));
 const zipAsset={pluginId:'dev.turboism.plugin.pydemo',version:'1.0.0',sha256:zipSha,fileName:zipName,mediaType:'application/zip',size:zipSize};
 const zipIndex={schemaVersion:1,catalogVersion:16,signedCatalogSha256:'e'.repeat(64),artifacts:[asset,zipAsset]};
 const zipGatewayUrl='https://api.turboism.dev/v1/plugins/artifacts/'+zipSha+'/'+zipName;
 const zipCdnUrl='https://dl.turboism.dev/plugins/'+zipSha+'/'+zipName;
 const bucket={
  async get(k,options){
   if(k===PLUGIN_INDEX_KEY){
    const value=JSON.stringify(zipIndex);
    return {size:new TextEncoder().encode(value).length,text:async()=>value};
   }
   if(k!==zipKey)return null;
   const range=options?.range;
   return {size:zipSize,body:range?zipBytes.slice(range.offset,range.offset+range.length):zipBytes};
  },
  async head(k){return k===zipKey?{size:zipSize}:null;}
 };
 const env={DOWNLOADS:bucket,PLUGIN_JAR_MIRROR_ENABLED:'true'};

 const redirect=await handlePluginJarGateway(new Request(zipGatewayUrl),env);
 assert.equal(redirect.status,302);
 assert.equal(redirect.headers.get('location'),zipCdnUrl);

 const full=await edge.fetch(new Request(zipCdnUrl),env);
 assert.equal(full.status,200);
 assert.equal(full.headers.get('content-type'),'application/zip');
 assert.equal(full.headers.get('content-length'),String(zipSize));
 assert.deepEqual([...new Uint8Array(await full.arrayBuffer())],[...zipBytes]);

 // Mismatched mediaType in index must fail closed with 503
 const mismatchedIndex={...zipIndex,artifacts:[{...zipAsset,mediaType:'application/java-archive'}]};
 const badEnv=fixture({inventory:mismatchedIndex});
 assert.equal((await edge.fetch(new Request(zipCdnUrl),badEnv)).status,503);
});

test('gateway and CDN allow 16 MiB and 32 MiB artifacts and isolate oversized entries without 503',async()=>{
 const sixteenMiB=16*1024*1024;
 const thirtyTwoMiB=32*1024*1024;
 assert.equal(MAX_ARTIFACT_BYTES,thirtyTwoMiB);
 assert.equal(MIRROR_MAX_ARTIFACT_BYTES,thirtyTwoMiB);

 const sha16='1'.repeat(64),name16='bundle-16mib-1.0.0.jar';
 const sha32='2'.repeat(64),name32='vendor-32mib-1.0.0.zip';
 const shaOver='3'.repeat(64),nameOver='oversized-1.0.0.zip';
 const asset16={pluginId:'dev.turboism.plugin.sixteen',version:'1.0.0',sha256:sha16,fileName:name16,mediaType:'application/java-archive',size:sixteenMiB};
 const asset32={pluginId:'dev.turboism.plugin.thirtytwo',version:'1.0.0',sha256:sha32,fileName:name32,mediaType:'application/zip',size:thirtyTwoMiB};
 const assetOver={pluginId:'dev.turboism.plugin.oversized',version:'1.0.0',sha256:shaOver,fileName:nameOver,mediaType:'application/zip',size:thirtyTwoMiB+1};
 const mixedIndex={schemaVersion:1,catalogVersion:17,signedCatalogSha256:'f'.repeat(64),artifacts:[asset16,asset32,assetOver]};

 const sampleBody=Uint8Array.from([9,8,7,6]);
 const sizesByKey=new Map([
  ['plugins/objects/'+sha16+'/'+name16,sixteenMiB],
  ['plugins/objects/'+sha32+'/'+name32,thirtyTwoMiB],
 ]);
 const bucket={
  async get(k,options){
   if(k===PLUGIN_INDEX_KEY){
    const value=JSON.stringify(mixedIndex);
    return {size:new TextEncoder().encode(value).length,text:async()=>value};
   }
   const expectedSize=sizesByKey.get(k);
   if(expectedSize===undefined)return null;
   const range=options?.range;
   return {size:expectedSize,body:range?sampleBody.slice(0,range.length):sampleBody};
  },
  async head(k){
   const expectedSize=sizesByKey.get(k);
   return expectedSize!==undefined?{size:expectedSize}:null;
  }
 };
 const env={DOWNLOADS:bucket,PLUGIN_JAR_MIRROR_ENABLED:'true'};

 // 16 MiB and 32 MiB entries succeed even when an oversized entry is in the same index
 const redirect16=await handlePluginJarGateway(new Request('https://api.turboism.dev/v1/plugins/artifacts/'+sha16+'/'+name16),env);
 assert.equal(redirect16.status,302);
 const redirect32=await handlePluginJarGateway(new Request('https://api.turboism.dev/v1/plugins/artifacts/'+sha32+'/'+name32),env);
 assert.equal(redirect32.status,302);

 const head32=await edge.fetch(new Request('https://dl.turboism.dev/plugins/'+sha32+'/'+name32,{method:'HEAD'}),env);
 assert.equal(head32.status,200);
 assert.equal(head32.headers.get('content-type'),'application/zip');
 assert.equal(head32.headers.get('content-length'),String(thirtyTwoMiB));

 const range32=await edge.fetch(new Request('https://dl.turboism.dev/plugins/'+sha32+'/'+name32,{headers:{Range:'bytes=0-3'}}),env);
 assert.equal(range32.status,206);
 assert.equal(range32.headers.get('content-range'),'bytes 0-3/'+thirtyTwoMiB);
 assert.deepEqual([...new Uint8Array(await range32.arrayBuffer())],[...sampleBody]);

 // Requesting the oversized entry returns 404 (skipped), not 503
 assert.equal(await lookupPluginJar(bucket,shaOver,nameOver),null);
 const overGateway=await handlePluginJarGateway(new Request('https://api.turboism.dev/v1/plugins/artifacts/'+shaOver+'/'+nameOver),env);
 assert.equal(overGateway.status,404);
 const overCdn=await edge.fetch(new Request('https://dl.turboism.dev/plugins/'+shaOver+'/'+nameOver),env);
 assert.equal(overCdn.status,404);

 // Structurally invalid size (0) still fails closed with 503
 const zeroIndex={...mixedIndex,artifacts:[{...asset16,size:0}]};
 assert.equal((await edge.fetch(new Request('https://dl.turboism.dev/plugins/'+sha16+'/'+name16),fixture({inventory:zeroIndex}))).status,503);
});

test('selectMirrorArtifacts accepts up to 32 MiB, skips oversized entries, and rejects structural errors',()=>{
 const sixteenMiB=16*1024*1024;
 const thirtyTwoMiB=32*1024*1024;
 const makeRel=(version,mediaType,fileName,size,shaChar)=>({
  version,
  status:'active',
  artifact:{
   mediaType,
   fileName,
   url:'https://github.com/example/plugin/releases/download/v'+version+'/'+fileName,
   sha256:shaChar.repeat(64),
   descriptorSha256:'e'.repeat(64),
   size,
  },
 });
 const catalog={
  plugins:[
   {
    id:'com.example.boundary',
    releases:[
     makeRel('1.0.0','application/java-archive','p-1.0.0.jar',sixteenMiB,'1'),
     makeRel('2.0.0','application/zip','p-2.0.0.zip',thirtyTwoMiB,'2'),
     makeRel('3.0.0','application/zip','p-3.0.0.zip',thirtyTwoMiB+1,'3'),
    ],
   },
  ],
 };
 const selected=selectMirrorArtifacts(catalog);
 assert.equal(selected.artifacts.length,2);
 assert.deepEqual(selected.artifacts.map(a=>a.version),['1.0.0','2.0.0']);
 assert.equal(selected.skippedOversized.length,1);
 assert.equal(selected.skippedOversized[0].version,'3.0.0');
 assert.equal(selected.skippedOversized[0].size,thirtyTwoMiB+1);

 // Structural violation (size: 0) still throws
 const badCatalog={
  plugins:[{id:'com.example.bad',releases:[makeRel('1.0.0','application/java-archive','bad-1.0.0.jar',0,'4')]}],
 };
 assert.throws(()=>selectMirrorArtifacts(badCatalog),/invalid artifact/);
});
