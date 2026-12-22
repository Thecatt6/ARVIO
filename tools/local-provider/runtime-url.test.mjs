import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFile } from 'node:fs/promises';

// Exercise the actual JS shipped by the Android host, with only the native
// URL parser mocked. These tests are deterministic and never access a network.
const source = await readFile(new URL('../../app/src/sideload/kotlin/com/arflix/tv/core/plugin/PluginRuntime.kt', import.meta.url), 'utf8');
const urlCode = source.slice(source.indexOf('// URL class'), source.indexOf('// Cheerio implementation'));
const context = vm.createContext({ __parse_url: (raw, base) => {
    const u = new URL(raw, base || undefined);
    return JSON.stringify({ href: u.href, username: u.username, password: u.password, protocol: u.protocol, host: u.host, hostname: u.hostname, port: u.port, pathname: u.pathname, search: u.search, hash: u.hash });
}});
vm.runInContext(urlCode, context);
const run = code => JSON.parse(JSON.stringify(vm.runInContext(code, context)));

test('query changes update the full URL and preserve its fragment', () => {
    const actual = run(`(() => { const u = new URL('https://example.org/items?lang=it#section');
        u.searchParams.set('q', 'a + b'); u.searchParams.append('lang', 'en');
        return [u.href, u.search, u.toString(), u.hash]; })()`);
    assert.deepEqual(actual, ['https://example.org/items?lang=it&q=a+%2B+b&lang=en#section', '?lang=it&q=a+%2B+b&lang=en', 'https://example.org/items?lang=it&q=a+%2B+b&lang=en#section', '#section']);
});
test('duplicates, empty values, embedded equals and plus decoding', () => {
    const actual = run(`(() => { const p = new URLSearchParams('?x=one&x=two&empty=&raw=a=b&space=a+b');
        return [p.getAll('x'), p.get('empty'), p.get('raw'), p.get('space'), p.toString()]; })()`);
    assert.deepEqual(actual, [['one','two'], '', 'a=b', 'a b', 'x=one&x=two&empty=&raw=a%3Db&space=a+b']);
});
test('set removes only matching duplicates; delete and sort update URL', () => {
    const actual = run(`(() => { const u = new URL('https://example.org/?z=1&x=old&z=2&x=old2#f');
        u.searchParams.set('x','new'); u.searchParams.sort();
        const sorted=u.href; u.searchParams.delete('x'); u.searchParams.delete('z');
        return [sorted, u.href, u.search]; })()`);
    assert.deepEqual(actual, ['https://example.org/?x=new&z=1&z=2#f','https://example.org/#f','']);
});
test('pair inputs and prototype-like names remain ordinary parameters', () => {
    const actual = run(`(() => { const p = new URLSearchParams([['__proto__','safe'],['a','1'],['a','2']]);
        const q = new URLSearchParams(p); q.set('a', '3');
        return [p.get('__proto__'),p.getAll('a'),q.entries()]; })()`);
    assert.deepEqual(actual, ['safe',['1','2'],[['__proto__','safe'],['a','3']]]);
});

test('relative HTTP URL resolution uses the native resolver', () => {
    assert.deepEqual(run(`(() => { const base = new URL('https://example.org/a/b');
        const u = new URL('../items', base); u.searchParams.set('page', '2');
        return [u.href, new URL('//other.example/path', base).href]; })()`),
        ['https://example.org/items?page=2', 'https://other.example/path']);
});
