/// <reference types="vite/client" />
import {describe, expect, it} from 'vitest';
import en from '../main/resources/javascript/locales/en.json';
import fr from '../main/resources/javascript/locales/fr.json';
import pt from '../main/resources/javascript/locales/pt.json';

/**
 * The review screen reads its labels from the i18n namespace of the module (formidable-review), under one key: `review`.
 * This test holds the locale files together: the same keys in every language, no blank text, no English left in the
 * other languages, and every key a component asks for exists.
 */

const FAMILY = 'review';

const sources = import.meta.glob('./**/*.tsx', {query: '?raw', import: 'default', eager: true}) as Record<string, string>;

function leafPaths(node: unknown, prefix = ''): string[] {
    if (node !== null && typeof node === 'object') {
        return Object.entries(node).flatMap(([key, value]) => leafPaths(value, prefix ? `${prefix}.${key}` : key));
    }

    return [prefix];
}

function resolve(node: unknown, path: string): unknown {
    return path.split('.').reduce<unknown>((current, key) => (current !== null && typeof current === 'object' ? (current as Record<string, unknown>)[key] : undefined), node);
}

describe('locales of the UI extension', () => {
    it('hold the one key of the module and nothing else', () => {
        expect(Object.keys(en)).toEqual([FAMILY]);
        expect(Object.keys(fr)).toEqual([FAMILY]);
        expect(Object.keys(pt)).toEqual([FAMILY]);
    });

    it('have the same keys in English, in French and in Portuguese', () => {
        expect(leafPaths(fr).sort()).toEqual(leafPaths(en).sort());
        expect(leafPaths(pt).sort()).toEqual(leafPaths(en).sort());
    });

    it('translate the labels, not copy them', () => {
        for (const path of ['status.approved', 'status.rejected', 'detail.approve', 'detail.reject', 'actions.retry', 'filter.all']) {
            expect(resolve(fr, `${FAMILY}.${path}`), `${path} in fr`).not.toBe(resolve(en, `${FAMILY}.${path}`));
            expect(resolve(pt, `${FAMILY}.${path}`), `${path} in pt`).not.toBe(resolve(en, `${FAMILY}.${path}`));
        }
    });

    it('have no blank text', () => {
        for (const locale of [en, fr, pt]) {
            for (const path of leafPaths(locale)) {
                expect(String(resolve(locale, path)).trim(), path).not.toBe('');
            }
        }
    });

    it('keep the same placeholders in every language', () => {
        const placeholders = (text: unknown) => [...String(text).matchAll(/\{\{(\w+)}}/g)].map(match => match[1]).sort();
        for (const path of leafPaths(en)) {
            expect(placeholders(resolve(fr, path)), `${path} in fr`).toEqual(placeholders(resolve(en, path)));
            expect(placeholders(resolve(pt, path)), `${path} in pt`).toEqual(placeholders(resolve(en, path)));
        }
    });
});

describe('the keys the components ask for', () => {
    const literalKeys = new Set<string>();
    const dynamicPrefixes = new Set<string>();
    for (const code of Object.values(sources)) {
        for (const match of code.matchAll(/\bt\(\s*'([A-Za-z0-9_.]+)'/g)) {
            literalKeys.add(match[1]);
        }

        for (const match of code.matchAll(/\bt\(\s*`([A-Za-z0-9_.]+)\.\$\{/g)) {
            dynamicPrefixes.add(match[1]);
        }
    }

    it('are found in the sources', () => {
        expect(literalKeys.size).toBeGreaterThan(30);
    });

    it('exist in English, in French and in Portuguese', () => {
        for (const key of literalKeys) {
            expect(typeof resolve(en, key), `${key} in en`).toBe('string');
            expect(typeof resolve(fr, key), `${key} in fr`).toBe('string');
            expect(typeof resolve(pt, key), `${key} in pt`).toBe('string');
        }
    });

    it('have an object behind every computed key, holding every status and state', () => {
        for (const prefix of dynamicPrefixes) {
            for (const locale of [en, fr, pt]) {
                expect(typeof resolve(locale, prefix), prefix).toBe('object');
            }
        }

        for (const status of ['new', 'inReview', 'approved', 'rejected']) {
            for (const locale of [en, fr, pt]) {
                expect(typeof resolve(locale, `${FAMILY}.status.${status}`), status).toBe('string');
                expect(typeof resolve(locale, `${FAMILY}.filter.${status}`), status).toBe('string');
            }
        }

        for (const state of ['pending', 'running', 'success', 'error']) {
            for (const locale of [en, fr, pt]) {
                expect(typeof resolve(locale, `${FAMILY}.actionState.${state}`), state).toBe('string');
            }
        }
    });

    it('use the namespace of the module, and no other', () => {
        for (const code of Object.values(sources)) {
            expect(code).not.toMatch(/formidable-extended-actions/);
            for (const namespace of code.matchAll(/useTranslation\('([^']+)'\)/g)) {
                expect(namespace[1]).toBe('formidable-review');
            }
        }
    });

    it('write no hardcoded text in a component', () => {
        for (const [file, code] of Object.entries(sources)) {
            expect(code, file).not.toMatch(/^\s*[A-Z][a-z]+(?: [a-z]+)+\s*$/m);
        }
    });
});
