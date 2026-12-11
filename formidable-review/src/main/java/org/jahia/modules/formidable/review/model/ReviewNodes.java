package org.jahia.modules.formidable.review.model;

/** The names of the node types, mixins, properties and nodes this module reads and writes. Never renamed: they are stored. */
public final class ReviewNodes {

    /** The engine's answer type. */
    public static final String SUBMISSION = "fmdb:formSubmission";
    /** The engine's per-form results entry. */
    public static final String FORM_RESULTS = "fmdb:formResults";
    /** The engine's form root marker. */
    public static final String FORM_ROOT = "fmdbmix:formRoot";
    /** The results root under a site. */
    public static final String RESULTS_ROOT = "formidable-results";
    /** The weak reference of a results entry to its form. */
    public static final String PARENT_FORM = "parentForm";
    /** The child of an answer holding the submitted values. */
    public static final String DATA = "data";
    /** The child of an answer holding the uploaded files. */
    public static final String FILES = "files";

    /** The mixin added to an answer by its first review action. */
    public static final String REVIEW_MIXIN = "fmdbrvmix:review";
    /** The node type of the record of an action run. */
    public static final String ACTION_RUN = "fmdbrv:actionRun";
    /** The prefix of the name of a run record. */
    public static final String RUN_PREFIX = "run-";
    /** The name of the list of actions on approval, a child of the form. */
    public static final String APPROVAL_ACTIONS = "approvalActions";

    /** Property: the status. */
    public static final String STATUS = "reviewStatus";
    /** Property: the assignee's username. */
    public static final String ASSIGNEE = "reviewAssignee";
    /** Property: the reviewer's notes. */
    public static final String NOTES = "reviewNotes";
    /** Property: the username of the reviewer who decided. */
    public static final String DECIDED_BY = "reviewDecidedBy";
    /** Property: when the decision was taken. */
    public static final String DECIDED_AT = "reviewDecidedAt";

    /** Run record property: the action node identifier. */
    public static final String RUN_ACTION_ID = "actionId";
    /** Run record property: the action node type. */
    public static final String RUN_ACTION_TYPE = "actionType";
    /** Run record property: the action title. */
    public static final String RUN_ACTION_NAME = "actionName";
    /** Run record property: the outcome. */
    public static final String RUN_OUTCOME = "outcome";
    /** Run record property: the error message. */
    public static final String RUN_MESSAGE = "message";
    /** Run record property: the code of a refusal of this module. */
    public static final String RUN_MESSAGE_KEY = "messageKey";
    /** Run record property: the number of attempts. */
    public static final String RUN_ATTEMPTS = "attempts";
    /** Run record property: when the last attempt started. */
    public static final String RUN_AT = "ranAt";
    /** Run record property: who started the last attempt. */
    public static final String RUN_BY = "ranBy";

    /** The permission checked on the site node. */
    public static final String PERMISSION = "formidableReviewResults";

    private ReviewNodes() {
    }
}
