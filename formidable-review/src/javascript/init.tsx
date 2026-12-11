import {registry} from '@jahia/ui-extender';
import i18next from 'i18next';
import {ReviewAction} from './review/ReviewAction';

/** The registry target of the Results page toolbar, declared by the Formidable engine. */
const RESULTS_TOOLBAR_TARGET = 'formidable-results/toolbar';

/**
 * The UI extension of formidable-review: the Review button of the Results page toolbar and its screen. Its labels are in
 * locales/<lang>.json, in the namespace of the module (formidable-review).
 */
export default function () {
    registry.add('callback', 'FormidableReview', {
        targets: ['jahiaApp-init:22'],
        callback: async () => {
            await i18next.loadNamespaces('formidable-review');

            registry.add('action', 'formidableResultsReview', {
                targets: [`${RESULTS_TOOLBAR_TARGET}:110`],
                component: ReviewAction
            });

            console.debug('%c Formidable Review is activated', 'color: #3c8cba');
        }
    });
}
