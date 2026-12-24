import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';

describe('docker/nginx.conf', () => {
  it('nginx deja pasar el WebSocket de dispositivos', () => {
    const conf = readFileSync(new URL('../../docker/nginx.conf', import.meta.url), 'utf8');
    const block = /location = \/api\/v1\/devices\/socket \{([^}]*)\}/.exec(conf)?.[1];
    expect(block).toBeDefined();
    expect(block).toContain('proxy_set_header Upgrade $http_upgrade');
    expect(block).toContain('proxy_set_header Connection "upgrade"');
    expect(block).toContain('proxy_http_version 1.1');
  });
});
