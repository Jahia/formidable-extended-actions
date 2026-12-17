package org.jahia.modules.formidable.review.service;

import org.jahia.modules.formidable.review.model.AnswerPage;
import org.jahia.modules.formidable.review.model.AnswerSummary;
import org.jahia.modules.formidable.review.model.ReviewNodes;
import org.jahia.modules.formidable.review.model.ReviewRefusal;
import org.jahia.modules.formidable.review.model.ReviewStatus;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;

import javax.jcr.AccessDeniedException;
import javax.jcr.ItemNotFoundException;
import javax.jcr.PathNotFoundException;
import javax.jcr.NodeIterator;
import javax.jcr.Property;
import javax.jcr.PropertyIterator;
import javax.jcr.RepositoryException;
import javax.jcr.Value;
import javax.jcr.query.Query;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the answers of a form and their review state, and writes that state, on the live workspace. Every method takes
 * the session of the call: this class holds none and keeps no state. The caller has checked the permission to review
 * on the site before it calls anything here; the lookups also pin each node to the site's results root, so a
 * caller-supplied identifier never reaches content outside it.
 */
class Answers {

    /** Longest value a list row carries; the detail carries values in full. */
    static final int ROW_VALUE_CUT = 200;
    private static final int COUNT_CAP = 100_000;

    /** The results root path of a site. */
    static String resultsRoot(String siteKey) {
        return "/sites/" + siteKey + "/" + ReviewNodes.RESULTS_ROOT;
    }

    /**
     * The results entry of a form: the child of the site's results root whose {@code parentForm} is the form. The
     * property is not indexed, so the entries are walked, as the engine does.
     *
     * @return the entry, or {@code null} when the form has no result yet
     */
    JCRNodeWrapper resultsEntry(JCRSessionWrapper session, String siteKey, String formId) throws RepositoryException {
        String root = resultsRoot(siteKey);
        if (!session.nodeExists(root)) {
            return null;
        }
        NodeIterator children = session.getNode(root).getNodes();
        while (children.hasNext()) {
            JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
            if (child.isNodeType(ReviewNodes.FORM_RESULTS) && child.hasProperty(ReviewNodes.PARENT_FORM)
                    && formId.equals(child.getProperty(ReviewNodes.PARENT_FORM).getString())) {
                return child;
            }
        }
        return null;
    }

    /** One page of the answers of an entry, with the count of each status. */
    AnswerPage page(JCRSessionWrapper session, JCRNodeWrapper entry, ReviewStatus filter, int offset, int limit)
            throws RepositoryException {
        String path = entry.getPath();
        Map<ReviewStatus, Long> counts = new EnumMap<>(ReviewStatus.class);
        for (ReviewStatus status : ReviewStatus.values()) {
            counts.put(status, count(session, ReviewQueries.answers(path, status)));
        }
        long total = filter == null ? counts.values().stream().mapToLong(Long::longValue).sum() : counts.get(filter);
        List<AnswerSummary> rows = new ArrayList<>();
        if (total > offset) {
            Query query = session.getWorkspace().getQueryManager()
                    .createQuery(ReviewQueries.answers(path, filter), Query.JCR_SQL2);
            query.setOffset(offset);
            query.setLimit(limit);
            NodeIterator nodes = query.execute().getNodes();
            while (nodes.hasNext()) {
                rows.add(summary((JCRNodeWrapper) nodes.nextNode(), ROW_VALUE_CUT));
            }
        }
        return new AnswerPage(total, counts, rows);
    }

    private static long count(JCRSessionWrapper session, String statement) throws RepositoryException {
        Query query = session.getWorkspace().getQueryManager().createQuery(statement, Query.JCR_SQL2);
        query.setLimit(COUNT_CAP);
        NodeIterator nodes = query.execute().getNodes();
        long size = nodes.getSize();
        if (size >= 0) {
            return size;
        }
        long counted = 0;
        while (nodes.hasNext()) {
            nodes.nextNode();
            counted++;
        }
        return counted;
    }

    /**
     * The answer of an identifier, only when it is an answer under the results root of the site.
     *
     * @throws ReviewRefusal "Permission denied" for any other node, so that the answer does not tell what it found
     */
    JCRNodeWrapper answer(JCRSessionWrapper session, String siteKey, String answerId) throws RepositoryException {
        JCRNodeWrapper node;
        try {
            node = session.getNodeByIdentifier(answerId);
        } catch (ItemNotFoundException | PathNotFoundException | AccessDeniedException e) {
            throw ReviewRefusal.permissionDenied();
        }
        if (!node.isNodeType(ReviewNodes.SUBMISSION) || !node.getPath().startsWith(resultsRoot(siteKey) + "/")) {
            throw ReviewRefusal.permissionDenied();
        }
        return node;
    }

    /** The status of an answer: new when it carries none. */
    ReviewStatus status(JCRNodeWrapper answer) throws RepositoryException {
        return answer.hasProperty(ReviewNodes.STATUS)
                ? ReviewStatus.ofStored(answer.getProperty(ReviewNodes.STATUS).getString())
                : ReviewStatus.NEW;
    }

    /** The answer as a list shows it, values cut at {@code valueCut} characters (0 keeps them whole). */
    AnswerSummary summary(JCRNodeWrapper answer, int valueCut) throws RepositoryException {
        return new AnswerSummary(answer.getIdentifier(), instant(answer, "jcr:created"), status(answer),
                string(answer, ReviewNodes.ASSIGNEE), string(answer, ReviewNodes.DECIDED_BY),
                instant(answer, ReviewNodes.DECIDED_AT), values(answer, valueCut));
    }

    /** The reviewer's notes, or {@code null}. */
    String notes(JCRNodeWrapper answer) throws RepositoryException {
        return string(answer, ReviewNodes.NOTES);
    }

    /**
     * The submitted values by field name, as the Save to JCR action wrote them under {@code data}. A property whose
     * name carries a namespace prefix is JCR's own and is left out.
     */
    Map<String, List<String>> values(JCRNodeWrapper answer, int cut) throws RepositoryException {
        Map<String, List<String>> values = new LinkedHashMap<>();
        if (!answer.hasNode(ReviewNodes.DATA)) {
            return values;
        }
        PropertyIterator properties = answer.getNode(ReviewNodes.DATA).getProperties();
        while (properties.hasNext()) {
            Property property = properties.nextProperty();
            String name = property.getName();
            if (name.indexOf(':') >= 0) {
                continue;
            }
            List<String> list = new ArrayList<>();
            if (property.isMultiple()) {
                for (Value value : property.getValues()) {
                    list.add(cut(value.getString(), cut));
                }
            } else {
                list.add(cut(property.getString(), cut));
            }
            values.put(name, list);
        }
        return values;
    }

    /** The names of the uploaded files, as {@code field/file}. */
    List<String> fileNames(JCRNodeWrapper answer) throws RepositoryException {
        List<String> names = new ArrayList<>();
        if (!answer.hasNode(ReviewNodes.FILES)) {
            return names;
        }
        NodeIterator fields = answer.getNode(ReviewNodes.FILES).getNodes();
        while (fields.hasNext()) {
            javax.jcr.Node field = fields.nextNode();
            NodeIterator files = field.getNodes();
            while (files.hasNext()) {
                names.add(field.getName() + "/" + files.nextNode().getName());
            }
        }
        return names;
    }

    /** Records an assignment: the assignee (empty releases it) and the status that follows. */
    void writeAssignment(JCRNodeWrapper answer, String assignee, ReviewStatus status) throws RepositoryException {
        ensureMixin(answer);
        if (assignee == null) {
            if (answer.hasProperty(ReviewNodes.ASSIGNEE)) {
                answer.getProperty(ReviewNodes.ASSIGNEE).remove();
            }
        } else {
            answer.setProperty(ReviewNodes.ASSIGNEE, assignee);
        }
        answer.setProperty(ReviewNodes.STATUS, status.value());
    }

    /** Records a decision with the reviewer's name and the time the server took it. */
    void writeDecision(JCRNodeWrapper answer, ReviewStatus decision, String notes, String reviewer, Instant at)
            throws RepositoryException {
        ensureMixin(answer);
        answer.setProperty(ReviewNodes.STATUS, decision.value());
        answer.setProperty(ReviewNodes.DECIDED_BY, reviewer);
        Calendar when = Calendar.getInstance();
        when.setTimeInMillis(at.toEpochMilli());
        answer.setProperty(ReviewNodes.DECIDED_AT, when);
        if (notes != null) {
            answer.setProperty(ReviewNodes.NOTES, notes);
        } else if (answer.hasProperty(ReviewNodes.NOTES)) {
            answer.getProperty(ReviewNodes.NOTES).remove();
        }
    }

    private static void ensureMixin(JCRNodeWrapper answer) throws RepositoryException {
        if (!answer.isNodeType(ReviewNodes.REVIEW_MIXIN)) {
            answer.addMixin(ReviewNodes.REVIEW_MIXIN);
        }
    }

    static String string(javax.jcr.Node node, String name) throws RepositoryException {
        return node.hasProperty(name) ? node.getProperty(name).getString() : null;
    }

    static Instant instant(javax.jcr.Node node, String name) throws RepositoryException {
        return node.hasProperty(name) ? node.getProperty(name).getDate().toInstant() : null;
    }

    private static String cut(String value, int limit) {
        return limit > 0 && value.length() > limit ? value.substring(0, limit) + "..." : value;
    }
}
