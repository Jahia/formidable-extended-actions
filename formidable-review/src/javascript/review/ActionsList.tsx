import React from 'react';
import {Button, Reload, Typography} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import type {ReviewAction} from './review.types';
import {formatDate, runMessage, stateOf} from './review.utils';
import {ActionStateChip} from './StatusChip';

interface ActionsListProps {
    actions: ReviewAction[];
    canRetry: boolean;
    isBusy: boolean;
    onRetry: () => void;
}

const wrap: React.CSSProperties = {minWidth: 0, whiteSpace: 'normal', overflowWrap: 'anywhere'};

/**
 * The actions on approval of the form, in order, and what each did for the answer: its state, the error of a failed run
 * and when it ran. A retry button runs again those that have not succeeded.
 */
export const ActionsList = ({actions, canRetry, isBusy, onRetry}: ActionsListProps) => {
    const {t} = useTranslation('formidable-review');

    if (actions.length === 0) {
        return <Typography data-sel-role="review-no-actions">{t('review.actions.none')}</Typography>;
    }

    return (
        <div style={{display: 'flex', flexDirection: 'column', gap: '8px'}}>
            <ol data-sel-role="review-actions" style={{margin: 0, padding: 0, listStyle: 'none', display: 'flex', flexDirection: 'column', gap: '8px'}}>
                {actions.map(action => (
                    <li
                        key={action.actionId}
                        data-sel-role="review-action"
                        style={{display: 'flex', flexDirection: 'column', gap: '4px', padding: '8px', border: '1px solid var(--color-gray_light40)'}}
                    >
                        <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '8px'}}>
                            <div style={wrap}><Typography weight="bold">{action.name}</Typography></div>
                            <ActionStateChip state={stateOf(action)}/>
                        </div>
                        {action.needsSensitiveValue && (
                            <div style={wrap}><Typography variant="caption">{t('review.actions.needsSensitive')}</Typography></div>
                        )}
                        {action.dependsOnSubmitter && (
                            <div style={wrap}><Typography variant="caption">{t('review.actions.dependsOnSubmitter')}</Typography></div>
                        )}
                        {!action.handlerAvailable && (
                            <div style={wrap}><Typography variant="caption">{t('review.actions.noHandler')}</Typography></div>
                        )}
                        {action.message && (
                            <div data-sel-role="review-action-message" style={wrap}><Typography variant="caption">{runMessage(action, t)}</Typography></div>
                        )}
                        {action.ranAt && (
                            <div style={wrap}>
                                <Typography variant="caption">
                                    {t('review.actions.ran', {
                                        date: formatDate(action.ranAt),
                                        user: action.ranBy ?? '',
                                        attempts: String(action.attempts ?? 1)
                                    })}
                                </Typography>
                            </div>
                        )}
                    </li>
                ))}
            </ol>
            {canRetry && (
                <div>
                    <Button
                        data-sel-role="review-retry"
                        variant="outlined"
                        icon={<Reload/>}
                        label={t('review.actions.retry')}
                        isDisabled={isBusy}
                        isLoading={isBusy}
                        onClick={onRetry}
                    />
                </div>
            )}
        </div>
    );
};
