import { describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { parse } from 'yaml';
import { makeTestApp } from './helpers.ts';

describe('contrato OpenAPI', () => {
  it('todas las rutas de la app están en el contrato y al revés', () => {
    const { app } = makeTestApp();
    const fromApp = new Set(
      app.routes
        .filter((r) => r.method !== 'ALL')
        .map((r) => `${r.method.toLowerCase()} ${r.path.replace(/^\/api\/v1/, '').replace(/:(\w+)/g, '{$1}')}`),
    );
    const doc = parse(readFileSync(new URL('../../api/openapi.yaml', import.meta.url), 'utf8')) as { paths: Record<string, Record<string, unknown>> };
    const fromDoc = new Set<string>();
    for (const [path, ops] of Object.entries(doc.paths)) {
      for (const m of Object.keys(ops)) if (['get', 'post', 'put', 'patch', 'delete'].includes(m)) fromDoc.add(`${m} ${path}`);
    }
    expect([...fromApp].toSorted()).toEqual([...fromDoc].toSorted());
  });
});
