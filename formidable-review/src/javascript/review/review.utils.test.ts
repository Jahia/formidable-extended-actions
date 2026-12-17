import {describe, expect, it} from 'vitest';
import type {Answer, FormFields, ReviewAction} from './review.types';
import {
    actionCounts,
    actionsToRetry,
    blockedActions,
    canRetry,
    columnFields,
    countOf,
    EMPTY_FIELDS,
    errorMessage,
    formatDate,
    runMessage,
    isDecided,
    isUsername,
    labelOf,
    offsetOf,
    orderedValues,
    pageCount,
    parseFormFields,
    statusColor,
    toAnswer,
    toPage,
    totalOf,
    valueOf
} from './review.utils';

const answer = (values: Array<[string, string[]]>, extra: Partial<Answer> = {}): Answer => ({
    id: 'a1',
    submittedAt: '2026-12-08T10:00:00.000Z',
    status: 'new',
    assignee: null,
    decidedBy: null,
    decidedAt: null,
    values: values.map(([name, list]) => ({name, values: list})),
    ...extra
});

const action = (id: string, extra: Partial<ReviewAction> = {}): ReviewAction => ({
    actionId: id,
    name: id,
    type: 'fmdbsfdc:createLeadAction',
    needsSensitiveValue: false,
    handlerAvailable: true,
    ...extra
});

const fields: FormFields = {order: ['email', 'name', 'message', 'country'], labels: new Map([['email', 'E-mail']])};

describe('status and decision', () => {
    it('knows a decision from a status in progress', () => {
        expect(isDecided({status: 'approved'})).toBe(true);
        expect(isDecided({status: 'rejected'})).toBe(true);
        expect(isDecided({status: 'new'})).toBe(false);
        expect(isDecided({status: 'inReview'})).toBe(false);
    });

    it('colours red nothing that is a status: red stays for a failed action', () => {
        for (const status of ['new', 'inReview', 'approved', 'rejected'] as const) {
            expect(statusColor(status)).not.toBe('danger');
        }
    });
});

describe('counts and pages', () => {
    const counts = [
        {status: 'new', count: 4},
        {status: 'approved', count: 2}
    ] as const;

    it('reads the count of a status, zero when the server sent none', () => {
        expect(countOf([...counts], 'new')).toBe(4);
        expect(countOf([...counts], 'rejected')).toBe(0);
        expect(totalOf([...counts])).toBe(6);
    });

    it('computes the page count and the offset of a page', () => {
        expect(pageCount(0, 25)).toBe(1);
        expect(pageCount(26, 25)).toBe(2);
        expect(pageCount(50, 25)).toBe(2);
        expect(offsetOf(1, 25)).toBe(0);
        expect(offsetOf(3, 25)).toBe(50);
        expect(offsetOf(0, 25)).toBe(0);
    });
});

describe('columns', () => {
    it('takes the first fields of the form that an answer filled, in the form order', () => {
        const page = [answer([['name', ['Ada']], ['email', ['a@x.org']], ['country', ['FR']]])];
        expect(columnFields(fields, page)).toEqual(['email', 'name', 'country']);
    });

    it('leaves out a field no answer of the page filled and keeps at most three', () => {
        const page = [answer([['email', ['a@x.org']], ['name', ['']], ['message', ['hi']], ['country', ['FR']]])];
        expect(columnFields(fields, page)).toEqual(['email', 'message', 'country']);
        expect(columnFields(fields, page, 2)).toEqual(['email', 'message']);
    });

    it('falls back to the order of the answers when the form is not known', () => {
        const page = [answer([['zeta', ['1']], ['alpha', ['2']]])];
        expect(columnFields(EMPTY_FIELDS, page)).toEqual(['zeta', 'alpha']);
    });

    it('labels a field with its title, else its name', () => {
        expect(labelOf('email', fields)).toBe('E-mail');
        expect(labelOf('name', fields)).toBe('name');
    });

    it('joins the values of a field and answers empty for a missing one', () => {
        const entry = answer([['choices', ['a', 'b']]]);
        expect(valueOf(entry, 'choices')).toBe('a, b');
        expect(valueOf(entry, 'other')).toBe('');
    });

    it('orders the values of an answer as the form does and keeps the fields the form lost last', () => {
        const entry = answer([['legacy', ['x']], ['name', ['Ada']], ['email', ['a@x.org']]]);
        expect(orderedValues(entry, fields).map(value => value.name)).toEqual(['email', 'name', 'legacy']);
    });
});

describe('actions on approval', () => {
    it('lists what needs a retry: only on an approved answer, and not what succeeded', () => {
        const actions = [action('one', {state: 'success'}), action('two', {state: 'error'}), action('three')];
        expect(actionsToRetry({status: 'approved', actions}).map(a => a.actionId)).toEqual(['two', 'three']);
        expect(canRetry({status: 'approved', actions})).toBe(true);
        expect(canRetry({status: 'rejected', actions})).toBe(false);
        expect(canRetry({status: 'new', actions})).toBe(false);
        expect(canRetry({status: 'approved', actions: [action('one', {state: 'success'})]})).toBe(false);
    });

    it('finds the actions that need a sensitive value', () => {
        const actions = [action('one'), action('two', {needsSensitiveValue: true})];
        expect(blockedActions(actions).map(a => a.actionId)).toEqual(['two']);
        expect(blockedActions([...actions, action('three', {dependsOnSubmitter: true})]).map(a => a.actionId)).toEqual(['two', 'three']);
        expect(blockedActions(undefined)).toEqual([]);
    });

    it('counts the states, an action with no state being pending', () => {
        expect(actionCounts([action('a'), action('b', {state: 'success'}), action('c', {state: 'error'})]))
            .toEqual({pending: 1, running: 0, success: 1, error: 1});
    });
});

describe('what the server sends', () => {
    it('turns a missing list of values into an empty one', () => {
        const parsed = toAnswer({id: 'a', submittedAt: null, status: 'new', assignee: null, decidedBy: null, decidedAt: null, values: null});
        expect(parsed.values).toEqual([]);
        expect(toAnswer({...parsed, values: [{name: 'x', values: null}]}).values).toEqual([{name: 'x', values: []}]);
    });

    it('shows the values of a list row from its preview and a single answer from its full values', () => {
        const base = {id: 'a', submittedAt: null, status: 'new' as const, assignee: null, decidedBy: null, decidedAt: null};
        expect(toAnswer({...base, preview: [{name: 'x', values: ['cut...']}]}).values).toEqual([{name: 'x', values: ['cut...']}]);
        expect(toAnswer({...base, values: [{name: 'x', values: ['whole']}], preview: []}).values).toEqual([{name: 'x', values: ['whole']}]);
    });

    it('reads a missing page as an empty one', () => {
        expect(toPage(undefined)).toEqual({totalCount: 0, counts: [], answers: []});
    });

    it('reads the fields of a form in order, without the ones that submit nothing', () => {
        const parsed = parseFormFields({
            jcr: {nodeById: {fields: {nodes: [{descendants: {nodes: [
                {name: 'email', displayName: 'E-mail'},
                {name: 'divider', displayName: 'divider', nonSubmittable: true},
                {name: 'name', displayName: 'name'}
            ]}}]}}}
        });
        expect(parsed.order).toEqual(['email', 'name']);
        expect(parsed.labels.get('email')).toBe('E-mail');
        expect(parsed.labels.has('name')).toBe(false);
        expect(parseFormFields(undefined)).toBe(EMPTY_FIELDS);
    });

    it('shows the message of a GraphQL error, not the whole error', () => {
        expect(errorMessage({graphQLErrors: [{message: 'Permission denied'}], message: 'long text'})).toBe('Permission denied');
        expect(errorMessage(new Error('network down'))).toBe('network down');
    });

    it('translates a refusal by its code, with the server text as the fallback', () => {
        const translate = (key: string, options?: Record<string, unknown>) => `${key}|${String(options?.max)}|${String(options?.defaultValue)}`;
        const error = {graphQLErrors: [{message: 'Too long', extensions: {code: 'notesTooLong', params: {max: '4000'}}}]};
        expect(errorMessage(error, translate)).toBe('review.error.codes.notesTooLong|4000|Too long');
        expect(errorMessage({graphQLErrors: [{message: 'No code'}]}, translate)).toBe('No code');
    });

    it('translates the recorded error of an action by its code', () => {
        const translate = (key: string, options?: Record<string, unknown>) => `${key}|${String(options?.defaultValue)}`;
        expect(runMessage({message: 'English text', messageKey: 'needsSensitive'}, translate)).toBe('review.runMessage.needsSensitive|English text');
        expect(runMessage({message: 'Boom', messageKey: null}, translate)).toBe('Boom');
        expect(runMessage({message: null, messageKey: null}, translate)).toBe('');
    });
});

describe('inputs', () => {
    it('accepts a Jahia username and refuses anything else', () => {
        expect(isUsername('jane.doe')).toBe(true);
        expect(isUsername('reviewer-1')).toBe(true);
        expect(isUsername('')).toBe(false);
        expect(isUsername('a b')).toBe(false);
        expect(isUsername("x'; --")).toBe(false);
        expect(isUsername('<img src=x>')).toBe(false);
    });

    it('formats a date, and gives back what it cannot read', () => {
        expect(formatDate(null)).toBe('');
        expect(formatDate('not a date')).toBe('not a date');
        expect(formatDate('2026-12-08T10:00:00.000Z')).not.toBe('');
        expect(formatDate('2026-12-08T10:00:00.000Z', 'fr')).toBe(new Date('2026-12-08T10:00:00.000Z').toLocaleString('fr'));
        expect(formatDate('2026-12-08T10:00:00.000Z', 'not a language tag')).not.toBe('');
    });
});
