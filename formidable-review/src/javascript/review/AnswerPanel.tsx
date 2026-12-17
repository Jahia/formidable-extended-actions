import React, {useState} from 'react';
import {Banner, Button, Check, Close, Input, Loader, Paper, Separator, Textarea, Typography} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import type {Answer, FormFields, ReviewAction} from './review.types';
import {
    blockedActions,
    canRetry as answerCanRetry,
    cleanUsername,
    formatDate,
    isDecided,
    isUsername,
    labelOf,
    MAX_NOTES,
    orderedValues
} from './review.utils';
import {StatusChip} from './StatusChip';
import {ActionsList} from './ActionsList';

interface AnswerPanelProps {
    answer: Answer | null;
    isLoading: boolean;
    fields: FormFields;
    /** What the form's actions on approval are, to tell the reviewer what an approval will run, before it is approved. */
    formActions: ReviewAction[];
    currentUser: string | null;
    isBusy: boolean;
    error: string | null;
    onAssign: (assignee: string | null) => void;
    onDecide: (decision: 'approved' | 'rejected', notes: string) => void;
    onRetry: () => void;
    onClose: () => void;
}

const wrap: React.CSSProperties = {minWidth: 0, whiteSpace: 'pre-wrap', overflowWrap: 'anywhere'};

/**
 * One answer: its values, its review (status, assignee, decision, notes) and the controls to assign, approve and
 * reject it, then the actions on approval with what they did. Every value is shown as text: nothing of the answer is
 * ever rendered as markup.
 */
export const AnswerPanel = ({
    answer,
    isLoading,
    fields,
    formActions,
    currentUser,
    isBusy,
    error,
    onAssign,
    onDecide,
    onRetry,
    onClose
}: AnswerPanelProps) => {
    const {t} = useTranslation('formidable-review');
    const [notes, setNotes] = useState('');
    const [assignee, setAssignee] = useState('');
    const [confirming, setConfirming] = useState<'approved' | 'rejected' | null>(null);

    if (!answer) {
        return (
            <aside data-sel-role="review-detail" style={asideStyle}>
                {isLoading ? <Loader size="big"/> : <Typography>{t('review.detail.select')}</Typography>}
            </aside>
        );
    }

    const decided = isDecided(answer);
    const actions = answer.actions && answer.actions.length > 0 ? answer.actions : formActions;
    const blocked = blockedActions(actions);
    const typed = cleanUsername(assignee);

    return (
        <aside data-sel-role="review-detail" style={asideStyle}>
            <div style={{overflowY: 'auto', flex: 1, minHeight: 0}}>
                <Paper hasPadding style={{display: 'flex', flexDirection: 'column', gap: '16px', boxShadow: 'none'}}>
                    <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: '8px'}}>
                        <Typography variant="heading" weight="bold">{t('review.detail.title')}</Typography>
                        <Button variant="ghost" size="small" icon={<Close/>} aria-label={t('review.detail.close')} onClick={onClose}/>
                    </div>

                    {error && (
                        <Banner variant="warning" title={t('review.error.title')}>
                            <div data-sel-role="review-error" style={wrap}>{error}</div>
                        </Banner>
                    )}
                    {answer.notice && (
                        <Banner variant="warning" title={t('review.notice.title')}>
                            <div data-sel-role="review-notice" style={wrap}>{t(`review.notice.${answer.notice}`)}</div>
                        </Banner>
                    )}
                    {answer.actionsProblem && (
                        <Banner variant="warning" title={t('review.detail.formProblemTitle')}>
                            <div style={wrap}>{t('review.detail.formNotPublished')}</div>
                        </Banner>
                    )}

                    <div style={{display: 'flex', flexDirection: 'column', gap: '4px'}}>
                        <div style={{display: 'flex', alignItems: 'center', gap: '8px'}}>
                            <StatusChip status={answer.status}/>
                            <Typography variant="caption">{formatDate(answer.submittedAt)}</Typography>
                        </div>
                        {answer.assignee && (
                            <Typography variant="caption">{t('review.detail.assignedTo', {user: answer.assignee})}</Typography>
                        )}
                        {answer.decidedBy && (
                            <Typography variant="caption">
                                {t('review.detail.decidedBy', {user: answer.decidedBy, date: formatDate(answer.decidedAt)})}
                            </Typography>
                        )}
                        {answer.notes && (
                            <div data-sel-role="review-notes" style={{...wrap, paddingTop: '4px'}}>
                                <Typography>{answer.notes}</Typography>
                            </div>
                        )}
                    </div>

                    <Separator/>
                    <Typography variant="subheading" weight="bold">{t('review.detail.answer')}</Typography>
                    <dl data-sel-role="review-values" style={{margin: 0, display: 'flex', flexDirection: 'column', gap: '8px'}}>
                        {orderedValues(answer, fields).map(entry => (
                            <div key={entry.name} style={{minWidth: 0}}>
                                <dt><Typography variant="caption" weight="bold">{labelOf(entry.name, fields)}</Typography></dt>
                                <dd style={{margin: 0, ...wrap}}><Typography>{entry.values.join(', ')}</Typography></dd>
                            </div>
                        ))}
                        {(answer.files ?? []).length > 0 && (
                            <div style={{minWidth: 0}}>
                                <dt><Typography variant="caption" weight="bold">{t('review.detail.files')}</Typography></dt>
                                <dd style={{margin: 0, ...wrap}}><Typography>{(answer.files ?? []).join(', ')}</Typography></dd>
                            </div>
                        )}
                    </dl>

                    <Separator/>
                    <Typography variant="subheading" weight="bold">{t('review.detail.actionsTitle')}</Typography>
                    {blocked.length > 0 && (
                        <Banner variant="warning" title={t('review.actions.blockedTitle')}>
                            <div data-sel-role="review-blocked" style={wrap}>
                                {t('review.actions.blocked', {names: blocked.map(action => action.name).join(', ')})}
                            </div>
                        </Banner>
                    )}
                    {!decided && actions.length > 0 && (
                        <Typography variant="caption">{t('review.actions.willRun', {count: actions.length})}</Typography>
                    )}
                    <ActionsList actions={actions} canRetry={answerCanRetry(answer)} isBusy={isBusy} onRetry={onRetry}/>

                    {!decided && (
                        <>
                            <Separator/>
                            <Typography variant="subheading" weight="bold">{t('review.detail.reviewTitle')}</Typography>
                            <Textarea
                                id="formidable-review-notes"
                                aria-label={t('review.detail.notes')}
                                placeholder={t('review.detail.notesPlaceholder')}
                                value={notes}
                                maxLength={MAX_NOTES}
                                isDisabled={isBusy}
                                onChange={event => setNotes(event.target.value)}
                            />
                            {confirming ? (
                                <div data-sel-role="review-confirm" style={{display: 'flex', flexDirection: 'column', gap: '8px'}}>
                                    <Banner variant="warning" title={t(`review.confirm.${confirming}Title`)}>
                                        <div style={wrap}>{t(`review.confirm.${confirming}`, {count: actions.length})}</div>
                                    </Banner>
                                    <div style={{display: 'flex', gap: '8px', flexWrap: 'wrap'}}>
                                        <Button
                                            data-sel-role="review-confirm-yes"
                                            color="accent"
                                            label={t('review.confirm.yes')}
                                            isDisabled={isBusy}
                                            isLoading={isBusy}
                                            onClick={() => {
                                                onDecide(confirming, notes);
                                                setConfirming(null);
                                            }}
                                        />
                                        <Button
                                            data-sel-role="review-confirm-no"
                                            variant="outlined"
                                            label={t('review.confirm.cancel')}
                                            isDisabled={isBusy}
                                            onClick={() => setConfirming(null)}
                                        />
                                    </div>
                                </div>
                            ) : (
                                <div style={{display: 'flex', gap: '8px', flexWrap: 'wrap'}}>
                                    <Button
                                        data-sel-role="review-approve"
                                        color="accent"
                                        icon={<Check/>}
                                        label={t('review.detail.approve')}
                                        isDisabled={isBusy}
                                        onClick={() => setConfirming('approved')}
                                    />
                                    <Button
                                        data-sel-role="review-reject"
                                        variant="outlined"
                                        icon={<Close/>}
                                        label={t('review.detail.reject')}
                                        isDisabled={isBusy}
                                        onClick={() => setConfirming('rejected')}
                                    />
                                </div>
                            )}

                            <Separator/>
                            <Typography variant="subheading" weight="bold">{t('review.detail.assignTitle')}</Typography>
                            <div style={{display: 'flex', gap: '8px', alignItems: 'center', flexWrap: 'wrap'}}>
                                {currentUser && answer.assignee !== currentUser && (
                                    <Button
                                        data-sel-role="review-assign-me"
                                        variant="outlined"
                                        label={t('review.detail.assignToMe')}
                                        isDisabled={isBusy}
                                        onClick={() => onAssign(currentUser)}
                                    />
                                )}
                                {answer.assignee && (
                                    <Button
                                        data-sel-role="review-release"
                                        variant="ghost"
                                        label={t('review.detail.release')}
                                        isDisabled={isBusy}
                                        onClick={() => onAssign(null)}
                                    />
                                )}
                            </div>
                            <div style={{display: 'flex', gap: '8px', alignItems: 'center'}}>
                                <Input
                                    data-sel-role="review-assignee-input"
                                    aria-label={t('review.detail.assigneeLabel')}
                                    placeholder={t('review.detail.assigneePlaceholder')}
                                    value={assignee}
                                    isDisabled={isBusy}
                                    onChange={event => setAssignee(event.target.value)}
                                />
                                <Button
                                    data-sel-role="review-assign"
                                    variant="outlined"
                                    label={t('review.detail.assign')}
                                    isDisabled={isBusy || !isUsername(typed)}
                                    onClick={() => onAssign(typed)}
                                />
                            </div>
                        </>
                    )}
                </Paper>
            </div>
        </aside>
    );
};

const asideStyle: React.CSSProperties = {
    flex: '0 0 480px',
    display: 'flex',
    flexDirection: 'column',
    height: '100%',
    backgroundColor: 'var(--color-light)',
    overflow: 'hidden'
};
