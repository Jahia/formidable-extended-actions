import {gql} from '@apollo/client';

const ANSWER_FIELDS = gql`
    fragment FormidableReviewAnswerFields on FormidableReviewAnswer {
        id
        submittedAt
        status
        assignee
        decidedBy
        decidedAt
        notes
        files
        actionsProblem
        notice
        values {
            name
            values
        }
        actions {
            actionId
            name
            type
            needsSensitiveValue
            dependsOnSubmitter
            handlerAvailable
            state
            message
            messageKey
            attempts
            ranAt
            ranBy
        }
    }
`;

export const CAN_REVIEW = gql`
    query FormidableReviewCanReview($siteKey: String!) {
        formidableReview {
            canReview(siteKey: $siteKey)
        }
    }
`;

export const ANSWERS = gql`
    query FormidableReviewAnswers($siteKey: String!, $formId: String!, $status: String, $offset: Int, $limit: Int) {
        formidableReview {
            answers(siteKey: $siteKey, formId: $formId, status: $status, offset: $offset, limit: $limit) {
                totalCount
                counts {
                    status
                    count
                }
                answers {
                    id
                    submittedAt
                    status
                    assignee
                    decidedBy
                    decidedAt
                    preview {
                        name
                        values
                    }
                }
            }
        }
    }
`;

export const ANSWER = gql`
    ${ANSWER_FIELDS}
    query FormidableReviewAnswer($siteKey: String!, $answerId: String!) {
        formidableReview {
            answer(siteKey: $siteKey, answerId: $answerId) {
                ...FormidableReviewAnswerFields
            }
        }
    }
`;

export const APPROVAL_ACTIONS = gql`
    query FormidableReviewApprovalActions($siteKey: String!, $formId: String!) {
        formidableReview {
            approvalActions(siteKey: $siteKey, formId: $formId) {
                actionId
                name
                type
                needsSensitiveValue
                dependsOnSubmitter
                handlerAvailable
            }
        }
    }
`;

export const ASSIGN = gql`
    ${ANSWER_FIELDS}
    mutation FormidableReviewAssign($siteKey: String!, $answerId: String!, $assignee: String) {
        formidableReview {
            assign(siteKey: $siteKey, answerId: $answerId, assignee: $assignee) {
                ...FormidableReviewAnswerFields
            }
        }
    }
`;

export const DECIDE = gql`
    ${ANSWER_FIELDS}
    mutation FormidableReviewDecide($siteKey: String!, $answerId: String!, $decision: String!, $notes: String) {
        formidableReview {
            decide(siteKey: $siteKey, answerId: $answerId, decision: $decision, notes: $notes) {
                ...FormidableReviewAnswerFields
            }
        }
    }
`;

export const RETRY = gql`
    ${ANSWER_FIELDS}
    mutation FormidableReviewRetry($siteKey: String!, $answerId: String!) {
        formidableReview {
            retryActions(siteKey: $siteKey, answerId: $answerId) {
                ...FormidableReviewAnswerFields
            }
        }
    }
`;

export const FORM_FIELDS = gql`
    query FormidableReviewFormFields($formId: String!, $language: String!) {
        jcr(workspace: LIVE) {
            nodeById(uuid: $formId) {
                uuid
                fields: children(names: ["fields"]) {
                    nodes {
                        descendants(typesFilter: {types: ["fmdbmix:formElement"], multi: ANY}) {
                            nodes {
                                name
                                displayName(language: $language)
                                nonSubmittable: isNodeType(type: {types: ["fmdbmix:nonSubmittable"]})
                            }
                        }
                    }
                }
            }
        }
    }
`;
