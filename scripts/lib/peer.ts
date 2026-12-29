import { once } from 'node:events';
import { createServer, type IncomingMessage } from 'node:http';
import { fields, requireQA, type Fields } from './contracts.ts';
import { withReverse, type Device } from './device.ts';

export interface Request {
  path: string;
  method: 'GET' | 'POST';
  authorization?: string;
  body?: Fields;
}

export interface Reply {
  status: number;
  data: unknown;
}

export const ok = (data: unknown): Reply => ({ status: 200, data });

export const grant = (token: string, seconds = 300) => ({
  token,
  expiresAt: new Date(Date.now() + seconds * 1000).toISOString(),
});

async function read(req: IncomingMessage, limit: number): Promise<Request> {
  const { url, method } = req;
  requireQA(url && url.startsWith('/api/v1/code/') && (method === 'GET' || method === 'POST'));
  const chunks: Buffer[] = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    requireQA(total <= limit);
    chunks.push(chunk);
  }
  const body = total ? fields(JSON.parse(Buffer.concat(chunks).toString('utf8'))) : undefined;
  requireQA(method === 'POST' || !body);
  return { path: url.slice('/api/v1'.length), method, authorization: req.headers.authorization, body };
}

export async function withPeer(
  target: Device,
  limit: number,
  route: (request: Request) => Promise<Reply> | Reply,
  run: (port: string) => Promise<void>,
  denied: (error: unknown) => number = () => 403,
) {
  const server = createServer(async (req, res) => {
    res.setHeader('Content-Type', 'application/json');
    res.setHeader('Cache-Control', 'no-store');
    try {
      const result = await route(await read(req, limit));
      const body = JSON.stringify(result.data);
      res.writeHead(result.status);
      res.end(body);
    } catch (error) {
      const status = denied(error);
      res.writeHead(Number.isInteger(status) && status >= 400 && status <= 599 ? status : 403);
      res.end('{}');
    }
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  try {
    const address = server.address();
    requireQA(address && typeof address !== 'string');
    await withReverse(target, String(address.port), run);
  } finally {
    server.close();
    server.closeAllConnections();
  }
}
