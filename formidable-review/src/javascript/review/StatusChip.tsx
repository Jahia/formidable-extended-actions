import React from 'react';
import {Chip} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import type {ActionState, ReviewStatus} from './review.types';
import {actionColor, statusColor} from './review.utils';

/** The status of an answer as a chip; the wrapping span carries the test hook, the Chip does not forward it. */
export const StatusChip = ({status}: {status: ReviewStatus}) => {
    const {t} = useTranslation('formidable-review');
    return (
        <span data-sel-role={`review-status-${status}`}>
            <Chip label={t(`review.status.${status}`)} color={statusColor(status)}/>
        </span>
    );
};

/** What an action on approval did for an answer, as a chip. */
export const ActionStateChip = ({state}: {state: ActionState}) => {
    const {t} = useTranslation('formidable-review');
    return (
        <span data-sel-role={`review-action-${state}`}>
            <Chip label={t(`review.actionState.${state}`)} color={actionColor(state)}/>
        </span>
    );
};
