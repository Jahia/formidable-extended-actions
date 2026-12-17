export type ReviewStatus = 'new' | 'inReview' | 'approved' | 'rejected';

export type ActionState = 'pending' | 'running' | 'success' | 'error';

export interface FieldValue {
    name: string;
    values: string[];
}

export interface ReviewAction {
    actionId: string;
    name: string;
    type: string;
    needsSensitiveValue: boolean;
    dependsOnSubmitter?: boolean;
    handlerAvailable: boolean;
    state?: ActionState;
    message?: string | null;
    messageKey?: string | null;
    attempts?: number;
    ranAt?: string | null;
    ranBy?: string | null;
}

export interface Answer {
    id: string;
    submittedAt: string | null;
    status: ReviewStatus;
    assignee: string | null;
    decidedBy: string | null;
    decidedAt: string | null;
    notes?: string | null;
    files?: string[];
    actionsProblem?: string | null;
    notice?: string | null;
    values: FieldValue[];
    actions?: ReviewAction[];
}

export interface StatusCount {
    status: ReviewStatus;
    count: number;
}

export interface AnswerPage {
    totalCount: number;
    counts: StatusCount[];
    answers: Answer[];
}

export interface FormFields {
    order: string[];
    labels: Map<string, string>;
}
