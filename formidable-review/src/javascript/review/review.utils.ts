import type {ActionState, Answer, AnswerPage, FormFields, ReviewAction, ReviewStatus, StatusCount} from './review.types';

export const STATUSES: ReviewStatus[] = ['new', 'inReview', 'approved', 'rejected'];

export const PAGE_SIZE_OPTIONS = [10, 25, 50, 100];

export const MAX_NOTES = 4000;

export const MAX_COLUMNS = 3;

export type ChipColor = 'default' | 'accent' | 'success' | 'warning' | 'danger';

const STATUS_COLORS: Record<ReviewStatus, ChipColor> = {
    new: 'default',
    inReview: 'accent',
    approved: 'success',
    rejected: 'warning'
};

const ACTION_COLORS: Record<ActionState, ChipColor> = {
    pending: 'default',
    running: 'accent',
    success: 'success',
    error: 'danger'
};

export const statusColor = (status: ReviewStatus): ChipColor => STATUS_COLORS[status] ?? 'default';

export const actionColor = (state: ActionState): ChipColor => ACTION_COLORS[state] ?? 'default';

export const isDecided = (answer: Pick<Answer, 'status'>): boolean => answer.status === 'approved' || answer.status === 'rejected';

export const countOf = (counts: StatusCount[], status: ReviewStatus): number => counts.find(entry => entry.status === status)?.count ?? 0;

export const totalOf = (counts: StatusCount[]): number => counts.reduce((sum, entry) => sum + entry.count, 0);

export function pageCount(totalCount: number, pageSize: number): number {
    return pageSize > 0 ? Math.max(1, Math.ceil(totalCount / pageSize)) : 1;
}

export function offsetOf(currentPage: number, pageSize: number): number {
    return Math.max(0, (currentPage - 1) * pageSize);
}

/** A date in the language of the back-office, not the one of the browser. */
export function formatDate(iso: string | null | undefined, language: string | undefined = uiContext().uilang): string {
    if (!iso) {
        return '';
    }

    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) {
        return iso;
    }

    try {
        return date.toLocaleString(language || undefined);
    } catch {
        return date.toLocaleString();
    }
}

/** The fields to show as columns: the first of the form's order that at least one answer of the page filled, else the order the answers bring. */
export function columnFields(fields: FormFields, answers: Answer[], max = MAX_COLUMNS): string[] {
    const filled = new Set<string>();
    const seen: string[] = [];
    for (const answer of answers) {
        for (const entry of answer.values) {
            if (entry.values.some(value => value.trim() !== '')) {
                filled.add(entry.name);
                if (!seen.includes(entry.name)) {
                    seen.push(entry.name);
                }
            }
        }
    }

    const ordered = fields.order.filter(name => filled.has(name));
    const rest = seen.filter(name => !ordered.includes(name));
    return [...ordered, ...rest].slice(0, max);
}

export function labelOf(name: string, fields: FormFields): string {
    return fields.labels.get(name) ?? name;
}

export function valueOf(answer: Pick<Answer, 'values'>, name: string): string {
    return answer.values.find(entry => entry.name === name)?.values.join(', ') ?? '';
}

/** Values in the order of the form first, the fields the form no longer has after, so that nothing disappears. */
export function orderedValues(answer: Pick<Answer, 'values'>, fields: FormFields): Answer['values'] {
    const rank = (name: string) => {
        const index = fields.order.indexOf(name);
        return index < 0 ? Number.MAX_SAFE_INTEGER : index;
    };

    return [...answer.values].sort((a, b) => rank(a.name) - rank(b.name));
}

export const stateOf = (action: ReviewAction): ActionState => action.state ?? 'pending';

/** An action that cannot run after the submission: it needs a sensitive value that is never stored, or the visitor who submitted. */
export const blockedActions = (actions: ReviewAction[] | undefined): ReviewAction[] =>
    (actions ?? []).filter(action => action.needsSensitiveValue || action.dependsOnSubmitter);

export const actionsToRetry = (answer: Pick<Answer, 'status' | 'actions'>): ReviewAction[] =>
    answer.status === 'approved' ? (answer.actions ?? []).filter(action => stateOf(action) !== 'success') : [];

export const canRetry = (answer: Pick<Answer, 'status' | 'actions'>): boolean => actionsToRetry(answer).length > 0;

export function actionCounts(actions: ReviewAction[] | undefined): Record<ActionState, number> {
    const counts: Record<ActionState, number> = {pending: 0, running: 0, success: 0, error: 0};
    for (const action of actions ?? []) {
        counts[stateOf(action)] += 1;
    }

    return counts;
}

/** The username to assign to when the reviewer types one: trimmed, and only what a Jahia username may hold. */
export function cleanUsername(value: string): string {
    return value.trim();
}

export const USERNAME = /^[A-Za-z0-9_.@+-]{1,100}$/;

export const isUsername = (value: string): boolean => USERNAME.test(value);

export type Translate = (key: string, options?: Record<string, unknown>) => string;

interface GraphqlErrorLike {
    message?: string;
    extensions?: {code?: string; params?: Record<string, string>};
}

/**
 * The text of an Apollo or network error, without its stack. A refusal of the server carries a code: with a translate
 * function the text is the one of the reviewer's language, the server's English text being the fallback.
 */
export function errorMessage(error: unknown, translate?: Translate): string {
    const candidate = error as {graphQLErrors?: GraphqlErrorLike[]; message?: string} | null | undefined;
    const refusal = candidate?.graphQLErrors?.find(entry => entry.message);
    if (refusal?.message && translate && refusal.extensions?.code) {
        return translate(`review.error.codes.${refusal.extensions.code}`, {
            ...(refusal.extensions.params ?? {}),
            defaultValue: refusal.message
        });
    }

    return refusal?.message ?? candidate?.message ?? String(error);
}

/** The error of a failed action: the text of its code in the reviewer's language when it has one, else the recorded text. */
export function runMessage(action: Pick<ReviewAction, 'message' | 'messageKey'>, translate: Translate): string {
    if (action.messageKey) {
        return translate(`review.runMessage.${action.messageKey}`, {defaultValue: action.message ?? action.messageKey});
    }

    return action.message ?? '';
}

interface RawFieldValues {
    values?: Array<{name: string; values?: string[] | null}> | null;
}

type RawAnswer = Omit<Answer, 'values'> & RawFieldValues & {preview?: RawFieldValues['values']};

/** The values of a single answer come in full as {@code values}; a row of a list carries them cut as {@code preview}. */
export function toAnswer(raw: RawAnswer): Answer {
    const {preview, ...rest} = raw;
    const source = raw.values && raw.values.length > 0 ? raw.values : preview ?? [];
    return {
        ...rest,
        values: source.map(entry => ({name: entry.name, values: entry.values ?? []}))
    };
}

export function toPage(raw: {totalCount: number; counts: StatusCount[]; answers: RawAnswer[]} | null | undefined): AnswerPage {
    return {
        totalCount: raw?.totalCount ?? 0,
        counts: raw?.counts ?? [],
        answers: (raw?.answers ?? []).map(toAnswer)
    };
}

interface FormFieldsResponse {
    jcr?: {
        nodeById?: {
            fields?: {
                nodes?: Array<{
                    descendants?: {nodes?: Array<{name?: string; displayName?: string; nonSubmittable?: boolean}>};
                }>;
            };
        };
    };
}

export const EMPTY_FIELDS: FormFields = {order: [], labels: new Map()};

export function parseFormFields(data: FormFieldsResponse | undefined): FormFields {
    const nodes = data?.jcr?.nodeById?.fields?.nodes?.[0]?.descendants?.nodes;
    if (!Array.isArray(nodes)) {
        return EMPTY_FIELDS;
    }

    const order: string[] = [];
    const labels = new Map<string, string>();
    for (const node of nodes) {
        if (!node.name || node.nonSubmittable) {
            continue;
        }

        order.push(node.name);
        if (node.displayName && node.displayName !== node.name) {
            labels.set(node.name, node.displayName);
        }
    }

    return {order, labels};
}

interface UiContext {
    uilang?: string;
    contextPath?: string;
}

export function uiContext(): UiContext {
    return (globalThis as typeof globalThis & {contextJsParameters?: UiContext}).contextJsParameters ?? {};
}
