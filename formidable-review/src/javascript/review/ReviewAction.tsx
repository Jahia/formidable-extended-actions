import React, {useState} from 'react';
import {useQuery} from '@apollo/client';
import {Button, Task} from '@jahia/moonstone';
import {useTranslation} from 'react-i18next';
import {CAN_REVIEW} from './graphql';
import {ReviewDialog} from './ReviewDialog';

/** The form of the Results page's selection, as much of it as this action reads. */
interface SelectedForm {
    displayName?: string;
    name?: string;
    parentForm?: {value?: string; refNode?: {uuid?: string; displayName?: string} | null} | null;
}

interface ReviewActionProps {
    siteKey: string;
    selectedForm?: SelectedForm | null;
}

/**
 * The Review button of the Results page toolbar (registered on `formidable-results/toolbar`): offered to a user the
 * server says may review on the site, enabled once a form with a stored form is selected, and opens the review screen.
 * The permission is the server's: this only hides the button.
 */
export const ReviewAction = ({siteKey, selectedForm}: ReviewActionProps) => {
    const {t} = useTranslation('formidable-review');
    const [isOpen, setIsOpen] = useState(false);
    const {data} = useQuery(CAN_REVIEW, {variables: {siteKey}, skip: !siteKey, fetchPolicy: 'network-only', errorPolicy: 'ignore'});

    if (!data?.formidableReview?.canReview) {
        return null;
    }

    const formId = selectedForm?.parentForm?.value ?? selectedForm?.parentForm?.refNode?.uuid ?? '';
    const label = selectedForm?.parentForm?.refNode?.displayName ?? selectedForm?.displayName ?? selectedForm?.name ?? '';

    return (
        <>
            <Button
                data-sel-role="review-open"
                variant="ghost"
                icon={<Task/>}
                label={t('review.action.label')}
                title={t('review.action.title')}
                isDisabled={!formId}
                onClick={() => setIsOpen(true)}
            />
            {isOpen && formId && (
                <ReviewDialog siteKey={siteKey} formId={formId} formLabel={label} onClose={() => setIsOpen(false)}/>
            )}
        </>
    );
};
