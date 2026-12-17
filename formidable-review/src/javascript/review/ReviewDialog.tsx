import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {useMutation, useQuery} from '@apollo/client';
import {Button, Close, Loader, Typography} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import {ANSWER, ANSWERS, APPROVAL_ACTIONS, ASSIGN, DECIDE, FORM_FIELDS, RETRY} from './graphql';
import type {Answer, ReviewAction, ReviewStatus} from './review.types';
import {
    countOf,
    EMPTY_FIELDS,
    errorMessage,
    offsetOf,
    parseFormFields,
    STATUSES,
    toAnswer,
    toPage,
    totalOf,
    uiContext
} from './review.utils';
import {AnswersTable} from './AnswersTable';
import {AnswerPanel} from './AnswerPanel';

interface ReviewDialogProps {
    siteKey: string;
    formId: string;
    formLabel: string;
    onClose: () => void;
}

type Filter = ReviewStatus | 'all';

const currentUsername = (): string | null => {
    const context = uiContext() as {user?: {username?: string}; userName?: string};
    return context.user?.username ?? context.userName ?? null;
};

/**
 * The review screen of a form, a modal dialog opened from the Results toolbar: the answers with a status column and a
 * status filter, the answer opened beside them with Approve, Reject and Assign, and what the actions on approval did.
 * Every call goes through the host's Apollo client; the server checks the permission on each one.
 */
const noticeOf = (result: unknown): string | null => {
    const root = (result as {data?: {formidableReview?: Record<string, {notice?: string | null} | null>}} | null)?.data?.formidableReview;
    const written = root ? Object.values(root)[0] : null;
    return written?.notice ?? null;
};

export const ReviewDialog = ({siteKey, formId, formLabel, onClose}: ReviewDialogProps) => {
    const {t} = useTranslation('formidable-review');
    const language = uiContext().uilang || 'en';
    const dialogRef = useRef<HTMLDialogElement | null>(null);
    const [filter, setFilter] = useState<Filter>('all');
    const [currentPage, setCurrentPage] = useState(1);
    const [pageSize, setPageSize] = useState(25);
    const [selectedId, setSelectedId] = useState<string | null>(null);
    const [panelError, setPanelError] = useState<string | null>(null);
    const [writeNotice, setWriteNotice] = useState<string | null>(null);

    const list = useQuery(ANSWERS, {
        variables: {
            siteKey,
            formId,
            status: filter === 'all' ? null : filter,
            offset: offsetOf(currentPage, pageSize),
            limit: pageSize
        },
        fetchPolicy: 'network-only'
    });
    const formFields = useQuery(FORM_FIELDS, {variables: {formId, language}, fetchPolicy: 'cache-first', errorPolicy: 'all'});
    const approvalActions = useQuery(APPROVAL_ACTIONS, {variables: {siteKey, formId}, fetchPolicy: 'network-only', errorPolicy: 'all'});
    const detail = useQuery(ANSWER, {
        variables: {siteKey, answerId: selectedId ?? ''},
        skip: !selectedId,
        fetchPolicy: 'cache-and-network'
    });

    const [assign, assigning] = useMutation(ASSIGN);
    const [decide, deciding] = useMutation(DECIDE);
    const [retry, retrying] = useMutation(RETRY);
    const isBusy = assigning.loading || deciding.loading || retrying.loading;

    const page = useMemo(() => toPage(list.data?.formidableReview?.answers), [list.data]);
    const fields = useMemo(() => (formFields.data ? parseFormFields(formFields.data) : EMPTY_FIELDS), [formFields.data]);
    const formActions: ReviewAction[] = useMemo(() => approvalActions.data?.formidableReview?.approvalActions ?? [], [approvalActions.data]);
    const selected: Answer | null = useMemo(() => {
        const raw = detail.data?.formidableReview?.answer;
        if (!raw || raw.id !== selectedId) {
            return null;
        }
        const answer = toAnswer(raw);
        return writeNotice ? {...answer, notice: writeNotice} : answer;
    }, [detail.data, selectedId, writeNotice]);

    useEffect(() => {
        const dialog = dialogRef.current;
        if (dialog && !dialog.open) {
            dialog.showModal();
        }
    }, []);

    const handleCancel = useCallback((event: React.SyntheticEvent<HTMLDialogElement>) => {
        event.preventDefault();
        onClose();
    }, [onClose]);

    const afterWrite = useCallback(async () => {
        setPanelError(null);
        await Promise.all([list.refetch(), selectedId ? detail.refetch() : Promise.resolve()]);
    }, [list, detail, selectedId]);

    const run = useCallback(async (call: () => Promise<unknown>) => {
        setPanelError(null);
        setWriteNotice(null);
        try {
            const result = await call();
            setWriteNotice(noticeOf(result));
            await afterWrite();
        } catch (error) {
            setPanelError(errorMessage(error, t));
        }
    }, [afterWrite, t]);

    const selectFilter = (next: Filter) => {
        setFilter(next);
        setCurrentPage(1);
        setWriteNotice(null);
        setSelectedId(null);
    };

    const counts = page.counts;
    const filterLabel = (value: Filter) => {
        const count = value === 'all' ? totalOf(counts) : countOf(counts, value);
        return `${t(`review.filter.${value}`)} (${count})`;
    };

    return (
        <dialog
            ref={dialogRef}
            data-sel-role="review-dialog"
            aria-label={t('review.dialog.title')}
            style={{width: '96vw', height: '92vh', maxWidth: '96vw', maxHeight: '92vh', padding: 0, border: 0, overflow: 'hidden'}}
            onCancel={handleCancel}
            onClose={onClose}
        >
            <div style={{display: 'flex', flexDirection: 'column', width: '100%', height: '100%', minWidth: 0, isolation: 'isolate', backgroundColor: 'var(--color-light)'}}>
                <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px', padding: '16px 24px', borderBottom: '1px solid var(--color-gray_light40)'}}>
                    <div style={{minWidth: 0}}>
                        <Typography variant="heading" weight="bold">{t('review.dialog.title')}</Typography>
                        <Typography variant="body">{formLabel}</Typography>
                    </div>
                    <Button
                        data-sel-role="review-close"
                        variant="ghost"
                        icon={<Close/>}
                        label={t('review.dialog.close')}
                        onClick={onClose}
                    />
                </div>

                <div
                    role="group"
                    aria-label={t('review.filter.label')}
                    data-sel-role="review-filters"
                    style={{display: 'flex', gap: '8px', flexWrap: 'wrap', padding: '12px 24px', borderBottom: '1px solid var(--color-gray_light40)'}}
                >
                    {(['all', ...STATUSES] as Filter[]).map(value => (
                        <Button
                            key={value}
                            data-sel-role={`review-filter-${value}`}
                            aria-pressed={filter === value}
                            variant={filter === value ? 'default' : 'outlined'}
                            color={filter === value ? 'accent' : 'default'}
                            size="small"
                            label={filterLabel(value)}
                            onClick={() => selectFilter(value)}
                        />
                    ))}
                </div>

                <div style={{display: 'flex', flex: 1, minHeight: 0, minWidth: 0, gap: '16px', padding: '16px', backgroundColor: 'var(--color-gray_light40)', overflow: 'hidden'}}>
                    <div style={{flex: '1 1 0', minWidth: 0, overflow: 'hidden'}}>
                        {list.loading && !list.data ? (
                            <div style={{display: 'flex', justifyContent: 'center', alignItems: 'center', height: '100%'}}><Loader size="big"/></div>
                        ) : list.error ? (
                            <Typography color="danger" data-sel-role="review-list-error">{errorMessage(list.error, t)}</Typography>
                        ) : page.answers.length === 0 ? (
                            <div data-sel-role="review-empty" style={{display: 'flex', justifyContent: 'center', alignItems: 'center', height: '100%', backgroundColor: 'var(--color-light)'}}>
                                <Typography variant="heading">{t('review.empty')}</Typography>
                            </div>
                        ) : (
                            <AnswersTable
                                answers={page.answers}
                                fields={fields}
                                selectedId={selectedId}
                                totalCount={page.totalCount}
                                currentPage={currentPage}
                                pageSize={pageSize}
                                onSelect={answer => {
                                    setPanelError(null);
                                    setWriteNotice(null);
                                    setSelectedId(answer.id);
                                }}
                                onPageChange={setCurrentPage}
                                onPageSizeChange={size => {
                                    setPageSize(size);
                                    setCurrentPage(1);
                                }}
                            />
                        )}
                    </div>
                    {selectedId && (
                        <AnswerPanel
                            key={selectedId}
                            answer={selected}
                            isLoading={detail.loading}
                            fields={fields}
                            formActions={formActions}
                            currentUser={currentUsername()}
                            isBusy={isBusy}
                            error={panelError ?? (detail.error ? errorMessage(detail.error, t) : null)}
                            onAssign={assignee => run(() => assign({variables: {siteKey, answerId: selectedId, assignee}}))}
                            onDecide={(decision, notes) => run(() => decide({variables: {siteKey, answerId: selectedId, decision, notes}}))}
                            onRetry={() => run(() => retry({variables: {siteKey, answerId: selectedId}}))}
                            onClose={() => {
                                setWriteNotice(null);
                                setSelectedId(null);
                            }}
                        />
                    )}
                </div>
            </div>
        </dialog>
    );
};
