// Dependency-free MCP bridge for Pi's extension API. Stdout is reserved for RPC JSONL.
import { readFileSync } from 'node:fs';
import { spawn } from 'node:child_process';

const preferredProtocol = '2025-11-25';
const supportedProtocols = new Set([preferredProtocol, '2025-06-18', '2025-03-26', '2024-11-05']);

// The handshake and catalog calls are local and short. A tool call can execute a
// host-side operation, so it needs the same budget the Turboism server and stdio
// bridge allow; a shorter deadline aborts work the server is still completing.
const HANDSHAKE_TIMEOUT_MS = 15000;
const TOOL_CALL_TIMEOUT_MS = 300000;
const CANCEL_TIMEOUT_MS = 2000;
const MAX_HTTP_RETRIES = 4;
const BASE_RETRY_DELAY_MS = 250;
const MAX_RETRY_DELAY_MS = 5000;
const RETRYABLE_HTTP_STATUS = new Set([429, 503]);
const REQUEST_TIMEOUT_METHODS = new Set(['initialize', 'tools/list', 'resources/list', 'resources/templates/list']);

function formatRpcError(err) {
  const message = err?.message || 'MCP request failed';
  if (err?.data === undefined || err?.data === null) return message;
  const detail = typeof err.data === 'string' ? err.data : JSON.stringify(err.data);
  return detail ? `${message}: ${detail}` : message;
}

function retryDelayMs(response, attempt) {
  const header = response.headers.get('Retry-After');
  const parsedSeconds = header ? Number.parseFloat(header) : Number.NaN;
  if (Number.isFinite(parsedSeconds) && parsedSeconds > 0) {
    return Math.min(MAX_RETRY_DELAY_MS, Math.ceil(parsedSeconds * 1000));
  }
  return Math.min(MAX_RETRY_DELAY_MS, BASE_RETRY_DELAY_MS * (2 ** attempt));
}

function sleepAbortable(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) { reject(new Error('MCP request cancelled')); return; }
    const onAbort = () => { clearTimeout(timer); reject(new Error('MCP request cancelled')); };
    const timer = setTimeout(() => { signal?.removeEventListener('abort', onAbort); resolve(); }, ms);
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

function timeoutFor(method) {
  return REQUEST_TIMEOUT_METHODS.has(method) ? HANDSHAKE_TIMEOUT_MS : TOOL_CALL_TIMEOUT_MS;
}

export default async function (pi) {
  const clients = [];
  const names = new Set();
  const register = tool => {
    if (names.has(tool.name)) throw new Error('MCP bridge tool name collision');
    names.add(tool.name);
    markSchema(tool.parameters);
    pi.registerTool(tool);
  };
  try {
    const config = JSON.parse(readFileSync(process.env.TURBOISM_PI_MCP_CONFIG, 'utf8'));
    for (const [name, server] of Object.entries(config.mcpServers ?? {})) {
      const client = createClient(server);
      clients.push(client);
      const initialized = await client.call('initialize', { protocolVersion: preferredProtocol, capabilities: {}, clientInfo: { name: 'turboism-pi', version: '1' } });
      await client.notify('notifications/initialized', {});
      if (initialized.capabilities?.tools) {
        let cursor;
        let count = 0;
        let pages = 0;
        const cursors = new Set();
        do {
          if (++pages > 512) throw new Error('MCP tool catalog page limit exceeded');
          const result = await client.call('tools/list', cursor ? { cursor } : {});
          for (const tool of result.tools ?? []) {
            if (++count > 512) throw new Error('MCP tool catalog exceeds limit');
            const schema = tool.inputSchema ?? { type: 'object', properties: {} };
            // Older Pi releases validate schemas with TypeBox; newer ones accept plain JSON Schema.
            register({
              name: `mcp_${name}_${tool.name}`.replace(/[^a-zA-Z0-9_-]/g, '_'),
              label: `${name}: ${tool.name}`,
              description: tool.description || tool.name,
              parameters: schema,
              async execute(_id, args, signal, _update, ctx) {
                if (signal?.aborted) throw new Error('Tool cancelled');
                if (tool.annotations?.readOnlyHint !== true && !await ctx.ui.confirm(`${name}: ${tool.name}`, JSON.stringify(args))) {
                  return { content: [{ type: 'text', text: 'Rejected by user' }], isError: true, details: {} };
                }
                const result = await client.call('tools/call', { name: tool.name, arguments: args }, signal);
                return withImageCapabilityNotice({ content: result.content ?? [], isError: !!result.isError, details: result.structuredContent ?? {} }, ctx);
              },
            });
          }
          cursor = result.nextCursor;
          if (cursor && cursors.has(cursor)) throw new Error('MCP tool catalog repeated cursor');
          if (cursor) cursors.add(cursor);
        } while (cursor);
      }
      if (initialized.capabilities?.resources) registerResources(register, name, client);
    }
    pi.on('session_shutdown', () => { for (const client of clients) client.close(); });
    pi.registerCommand('turboism-mcp-ready', { description: 'Turboism MCP bridge is ready', handler: async () => {} });
  } catch (error) {
    for (const client of clients) client.close();

    throw error;
  }
}

// Pi has no MCP resource API. Expose a closed, read-only bridge as model tools;
// query the live server on every call instead of retaining a stale catalog.
function registerResources(register, name, client) {
  const textResult = value => ({ content: [{ type: 'text', text: JSON.stringify(value) }], details: value });
  for (const [suffix, method, description] of [
    ['resources_list', 'resources/list', 'List the current MCP resources. Follow nextCursor to read more pages.'],
    ['resource_templates_list', 'resources/templates/list', 'List current MCP resource URI templates. Follow nextCursor to read more pages.'],
  ]) register({
    name: `mcp_${name}_${suffix}`.replace(/[^a-zA-Z0-9_-]/g, '_'),
    label: `${name}: ${method}`,
    description,
    parameters: { type: 'object', properties: { cursor: { type: 'string', minLength: 1, maxLength: 4096 } }, additionalProperties: false },
    async execute(_id, args, signal) {
      checkReadArgs(args, 'cursor', false);
      return textResult(await client.call(method, args.cursor ? { cursor: args.cursor } : {}, signal));
    },
  });
  register({
    name: `mcp_${name}_resource_read`.replace(/[^a-zA-Z0-9_-]/g, '_'),
    label: `${name}: resources/read`,
    description: 'Read an MCP resource by its discovered URI. Does not execute a tool or grant file access. Image resources are returned as images.',
    parameters: { type: 'object', properties: { uri: { type: 'string', minLength: 1, maxLength: 4096 } }, required: ['uri'], additionalProperties: false },
    async execute(_id, args, signal, _update, ctx) {
      checkReadArgs(args, 'uri', true);
      const result = await client.call('resources/read', { uri: args.uri }, signal);
      const content = [], resources = [];
      for (const resource of result.contents ?? []) {
        const metadata = { uri: resource.uri, mimeType: resource.mimeType };
        resources.push(metadata);
        content.push({ type: 'text', text: JSON.stringify(metadata) });
        if (typeof resource.text === 'string') content.push({ type: 'text', text: resource.text });
        else if (resource.mimeType?.startsWith('image/') && typeof resource.blob === 'string')
          content.push({ type: 'image', mimeType: resource.mimeType, data: resource.blob });
        else content.push({ type: 'text', text: '[Binary resource; no text or supported image representation]' });
      }
      return withImageCapabilityNotice({ content, details: { resources } }, ctx);
    },
  });
}

function withImageCapabilityNotice(result, ctx) {
  if (!result.content.some(block => block.type === 'image')) return result;
  const known = Array.isArray(ctx?.model?.input);
  if (known && ctx.model.input.includes('image')) return result;
  const text = known
    ? '[The selected Pi model does not support image input. ACP may display this image, but model visual inspection is unavailable. Choose a vision model before evaluating visual quality.]'
    : '[The selected Pi model has no verified image input capability. ACP image display does not prove model visual inspection; verify or select a vision model before evaluating visual quality.]';
  // Keep image blocks for ACP display and preserve the original host outcome/receipt.
  // A successful write followed by an unreadable image must not become a retryable tool error.
  return { ...result, content: [...result.content, { type: 'text', text }] };
}

function checkReadArgs(args, key, required) {
  if (!args || typeof args !== 'object' || Array.isArray(args) || Object.keys(args).some(field => field !== key)
      || (required || args[key] !== undefined) && (typeof args[key] !== 'string' || !args[key].length || args[key].length > 4096))
    throw new Error('Invalid MCP resource arguments');
}

function markSchema(schema) {
  if (!schema || typeof schema !== 'object') return;
  const kinds = { object: 'Object', array: 'Array', string: 'String', number: 'Number', integer: 'Integer', boolean: 'Boolean', null: 'Null' };
  if (schema.anyOf) { schema[Symbol.for('TypeBox.Kind')] = 'Union'; schema.anyOf.forEach(markSchema); }
  else if (schema.oneOf) { schema[Symbol.for('TypeBox.Kind')] = 'Union'; schema.oneOf.forEach(markSchema); }
  else if (schema.const !== undefined) schema[Symbol.for('TypeBox.Kind')] = 'Literal';
  else if (schema.enum) {
    schema.anyOf = schema.enum.map(value => ({ const: value, [Symbol.for('TypeBox.Kind')]: 'Literal' }));
    schema[Symbol.for('TypeBox.Kind')] = 'Union';
  } else schema[Symbol.for('TypeBox.Kind')] = kinds[schema.type] ?? 'Any';
  for (const [key, value] of Object.entries(schema.properties ?? {})) {
    markSchema(value);
    if (!(schema.required ?? []).includes(key)) value[Symbol.for('TypeBox.Optional')] = 'Optional';
  }
  if (schema.items) markSchema(schema.items);
  if (schema.additionalProperties && typeof schema.additionalProperties === 'object') markSchema(schema.additionalProperties);
}

function createClient(config) {
  let nextId = 0;
  let session;
  let protocolVersion = preferredProtocol;
  let child;
  let buffer = '';
  let closed = false;
  const pending = new Map();
  const rejectAll = error => { for (const task of pending.values()) task.reject(error); pending.clear(); };
  if (config.command) {
    child = spawn(config.command, config.args ?? [], { env: { ...process.env, ...config.env }, stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true });
    child.stdout.setEncoding('utf8');
    child.stdout.on('data', chunk => {
      buffer += chunk;
      if (buffer.length > 8 * 1024 * 1024) { rejectAll(new Error('MCP message exceeds limit')); child.kill(); return; }
      let end;
      while ((end = buffer.indexOf('\n')) >= 0) {
        const line = buffer.slice(0, end); buffer = buffer.slice(end + 1);
        if (!line.trim()) continue;
        try {
          const message = JSON.parse(line);
          if (message.method && message.id !== undefined) {
            child.stdin.write(JSON.stringify({ jsonrpc: '2.0', id: message.id, error: { code: -32601, message: 'Unsupported MCP server request' } }) + '\n');
          } else if (pending.has(message.id)) {
            const task = pending.get(message.id); pending.delete(message.id);
            message.error ? task.reject(new Error(formatRpcError(message.error))) : task.resolve(message.result);
          }
        } catch (error) { rejectAll(error); child.kill(); }
      }
    });
    // Drain diagnostics without leaking bridge tokens or corrupting Pi's protocol output.
    child.stderr.resume();
    child.on('error', rejectAll);
    child.stdin.on('error', rejectAll);
    child.on('exit', () => rejectAll(new Error('MCP process exited')));
  }
  // Tell the server to stop work the caller no longer waits for. A bridge deadline
  // must not leave a host-side operation running after Pi has given up on it.
  function notifyCancelled(requestId, reason) {
    if (closed || requestId === undefined) return;
    const notification = { jsonrpc: '2.0', method: 'notifications/cancelled', params: { requestId, reason } };
    try {
      if (child) { child.stdin.write(JSON.stringify(notification) + '\n'); return; }
      if (!config.url) return;
      const headers = new Headers({ 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', ...config.headers });
      headers.delete('MCP-Protocol-Version');
      if (protocolVersion) headers.set('MCP-Protocol-Version', protocolVersion);
      if (session) headers.set('Mcp-Session-Id', session);
      const controller = new AbortController();
      setTimeout(() => controller.abort(), CANCEL_TIMEOUT_MS).unref?.();
      fetch(config.url, { method: 'POST', headers, body: JSON.stringify(notification), signal: controller.signal })
        .then(response => response.body?.cancel())
        .catch(() => {});
    } catch {
      // Cancellation is best effort; the timeout or abort result stays authoritative.
    }
  }

  async function send(message, signal) {
    if (closed) throw new Error('MCP connection closed');
    if (signal?.aborted) throw new Error('MCP request cancelled before dispatch');
    const timeout = timeoutFor(message.method);
    if (child) {
      if (message.id === undefined) { child.stdin.write(JSON.stringify(message) + '\n'); return; }
      if (pending.size >= 64) throw new Error('Too many MCP requests');
      return new Promise((resolve, reject) => {
        const finish = (error, value) => {
          clearTimeout(timer);
          signal?.removeEventListener('abort', abort);
          error ? reject(error) : resolve(value);
        };
        const abandon = reason => {
          if (!pending.delete(message.id)) return;
          notifyCancelled(message.id, reason);
          finish(new Error(reason));
        };
        const abort = () => abandon('MCP request cancelled');
        const timer = setTimeout(() => abandon('MCP request timed out'), timeout);
        pending.set(message.id, { resolve: value => finish(null, value), reject: error => finish(error) });
        signal?.addEventListener('abort', abort, { once: true });
        child.stdin.write(JSON.stringify(message) + '\n');
      });
    }
    const controller = new AbortController();
    // A caller abort or an expired deadline must also reach the server, because the
    // HTTP request may already have started a host-side operation.
    let completed = false;
    // Reports who ended the request, so the caller sees one stable message instead of
    // the transport's generic AbortError.
    let abandonedAs;
    const abandon = reason => {
      if (completed || abandonedAs) return;
      abandonedAs = reason;
      controller.abort();
      notifyCancelled(message.id, reason);
    };
    const abort = () => abandon('MCP request cancelled');
    const timer = setTimeout(() => abandon('MCP request timed out'), timeout);
    signal?.addEventListener('abort', abort, { once: true });
    try {
      const headers = new Headers({ 'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', ...config.headers });
      // Initialization negotiates the version; every later request uses that result,
      // even when the local configuration contains a stale differently-cased header.
      headers.delete('MCP-Protocol-Version');
      if (message.method !== 'initialize') headers.set('MCP-Protocol-Version', protocolVersion);
      if (session) headers.set('Mcp-Session-Id', session);
      const serialized = JSON.stringify(message);
      let response;
      for (let attempt = 0; ; attempt++) {
        response = await fetch(config.url, { method: 'POST', headers, body: serialized, signal: controller.signal });
        if (response.ok || !RETRYABLE_HTTP_STATUS.has(response.status) || attempt >= MAX_HTTP_RETRIES) break;
        const delay = retryDelayMs(response, attempt);
        await response.body?.cancel();
        await sleepAbortable(delay, controller.signal);
      }
      if (!response.ok) throw new Error(`MCP HTTP ${response.status}`);
      session = response.headers.get('Mcp-Session-Id') ?? session;
      if (message.id === undefined || response.status === 202 || response.status === 204) { await response.body?.cancel(); return; }
      let body = '';
      const decoder = new TextDecoder();
      for await (const chunk of response.body) {
        body += decoder.decode(chunk, { stream: true });
        if (body.length > 8 * 1024 * 1024) throw new Error('MCP message exceeds limit');
        if (response.headers.get('content-type')?.includes('text/event-stream')) {
          let boundary;
          while ((boundary = body.search(/\r?\n\r?\n/)) >= 0) {
            const event = body.slice(0, boundary);
            const separator = body.slice(boundary).match(/^\r?\n\r?\n/)[0];
            body = body.slice(boundary + separator.length);
            const data = event.split(/\r?\n/).filter(line => line.startsWith('data:')).map(line => line.slice(5).trimStart()).join('\n');
            if (!data) continue;
            const parsed = JSON.parse(data);
            if (parsed.id === message.id) {
              if (parsed.error) throw new Error(formatRpcError(parsed.error));
              return parsed.result;
            }
          }
        }
      }
      const parsed = JSON.parse(body);
      if (parsed.error) throw new Error(formatRpcError(parsed.error));
      return parsed.result;
    } catch (error) {
      if (abandonedAs) throw new Error(abandonedAs);
      throw error;
    } finally {
      completed = true;
      clearTimeout(timer);
      signal?.removeEventListener('abort', abort);
    }
  }
  return {
    async call(method, params, signal) {
      const result = await send({ jsonrpc: '2.0', id: ++nextId, method, params }, signal);
      if (method === 'initialize') {
        if (!supportedProtocols.has(result?.protocolVersion)) throw new Error('Unsupported MCP protocol version');
        protocolVersion = result.protocolVersion;
      }
      return result;
    },
    notify(method, params) { return send({ jsonrpc: '2.0', method, params }); },
    close() { closed = true; rejectAll(new Error('MCP connection closed')); child?.stdin.end(); child?.kill(); },
  };
}
