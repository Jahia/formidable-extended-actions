package org.jahia.modules.formidable.cases;

import org.jahia.modules.formidable.cases.CaseRecords.CaseRecord;
import org.jahia.modules.formidable.cases.CaseRecords.NewCase;
import org.jahia.modules.formidable.cases.CaseRecords.StepEntry;
import org.jahia.modules.formidable.cases.CaseRecords.Transition;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.InvalidItemStateException;
import javax.jcr.ItemExistsException;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;
import javax.jcr.query.Query;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Comparator;
import java.util.GregorianCalendar;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * Where the cases live: {@code /sites/<site>/formidable-cases/<year>/<reference>}, in the {@code live} workspace, as nodes
 * of type {@code fmdbcs:case} with one {@code fmdbcs:step} child per filled step.
 *
 * <p><b>Why a system session, and why it is the exception CLAUDE.md rule 1 allows.</b> A case is written by a
 * signed-in visitor on a node the visitor does not own and cannot read: the reader role grants {@code jcr:read_live} and
 * nothing that writes, and a case must stay invisible to the repository's other readers (an applicant must not read another
 * applicant's case, a group must not read what its step does not show). The system session is used after the caller
 * ({@link CaseStepAction}, {@link CaseViews}) has checked the user, the group and the step, and the module is enabled on the
 * site. The store writes only case nodes under names it builds itself (a reference from a validated prefix, the year and a
 * sequence it counted), never a path or a name the visitor sent. The user name of the actor is recorded on what is written.</p>
 *
 * <p><b>Live, never published</b> (rule 2's exception): visitor data, written straight to {@code live} and kept when an editor
 * publishes the site ({@code j:originWS=live}). The folder breaks ACL inheritance and grants nothing, so the site's reader
 * role, authors and administrators see nothing in the tree; Results, exports and Analytics read only
 * {@code formidable-results}.</p>
 *
 * <p>Threading: a stateless singleton; every call opens its own session. Two writers of the same case, or of the next
 * reference, are serialised in one JVM by a lock, and across a cluster by the repository: a second node with the same name
 * fails its save and the caller retries (a reference) or answers a conflict (a step).</p>
 */
@Component(service = CaseRepository.class, immediate = true)
public class JcrCaseRepository implements CaseRepository {

    private static final Logger log = LoggerFactory.getLogger(JcrCaseRepository.class);

    /** The folder under the site node. */
    public static final String FOLDER = "formidable-cases";
    static final String LIVE = "live";
    static final String TYPE_FOLDER = "fmdbcs:casesFolder";
    static final String TYPE_YEAR = "fmdbcs:yearFolder";
    static final String TYPE_CASE = "fmdbcs:case";
    static final String TYPE_STEP = "fmdbcs:step";
    private static final String P_LAST_SEQ = "lastSeq";
    private static final String P_TYPE = "caseType";
    private static final String P_APPLICANT = "applicant";
    private static final String P_TITLE = "formTitle";
    private static final String P_LANGUAGE = "language";
    private static final String P_STATUS = "status";
    private static final String P_CURRENT = "currentStep";
    private static final String P_GROUP = "waitingGroup";
    private static final String P_PAGE = "waitingPage";
    private static final String P_CREATED = "createdAt";
    private static final String P_UPDATED = "updatedAt";
    private static final String P_INDEX = "stepIndex";
    private static final String P_BY = "filledBy";
    private static final String P_AT = "filledAt";
    private static final String P_FORM = "formId";
    private static final String P_VALUES = "values";
    private static final String P_DECISION = "decision";
    private static final String P_COMMENT = "comment";
    private static final String P_VISIBLE = "applicantVisible";
    private static final Pattern SITE_KEY = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern GROUP = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final int MAX_NAME = 256;
    private static final int ATTEMPTS = 8;
    private static final int STRIPES = 64;

    private final Object sequenceLock = new Object();
    private final Object[] stepLocks = newLocks();

    private static Object[] newLocks() {
        Object[] locks = new Object[STRIPES];
        for (int i = 0; i < STRIPES; i++) {
            locks[i] = new Object();
        }
        return locks;
    }

    @Override
    public CaseRecord create(String siteKey, NewCase request, StepEntry first, Transition after) throws RepositoryException {
        checkSite(siteKey);
        String applicant = request.applicant();
        if (!CaseRef.validPrefix(request.prefix()) || applicant == null || applicant.isBlank() || applicant.length() > MAX_NAME) {
            throw new IllegalArgumentException("not a valid case to create");
        }
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null,
                session -> createIn(session, siteKey, request, first, after));
    }

    /** Allocates the next reference of the year in {@code session} and writes the case; the body of {@link #create}. */
    CaseRecord createIn(JCRSessionWrapper session, String siteKey, NewCase request, StepEntry first, Transition after)
            throws RepositoryException {
        synchronized (sequenceLock) {
            JCRNodeWrapper folder = folderOf(session, siteKey);
            int year = first.filledAt().atZone(ZoneOffset.UTC).getYear();
            String yearPath = childOrCreate(session, folder, String.valueOf(year), TYPE_YEAR).getPath();
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                CaseRecord created = tryCreate(session, yearPath, year, request, first, after);
                if (created != null) {
                    return created;
                }
            }
            throw new RepositoryException("a case reference could not be allocated");
        }
    }

    /** One attempt at the next reference; {@code null} when the save failed and the counter must be read again. */
    private static CaseRecord tryCreate(JCRSessionWrapper session, String yearPath, int year, NewCase request,
                                        StepEntry first, Transition after) throws RepositoryException {
        JCRNodeWrapper yearNode = session.getNode(yearPath);
        long next = yearNode.hasProperty(P_LAST_SEQ) ? yearNode.getProperty(P_LAST_SEQ).getLong() + 1 : 1;
        String ref = CaseRef.format(request.prefix(), year, next);
        while (yearNode.hasNode(ref)) {
            // the counter is behind the names (a restored or imported year folder): skip what exists
            next++;
            ref = CaseRef.format(request.prefix(), year, next);
        }
        try {
            JCRNodeWrapper node = yearNode.addNode(ref, TYPE_CASE);
            node.setProperty(P_TYPE, request.caseType());
            node.setProperty(P_APPLICANT, request.applicant());
            node.setProperty(P_TITLE, request.formTitle());
            node.setProperty(P_LANGUAGE, request.language() == null ? "" : request.language());
            node.setProperty(P_CREATED, calendarOf(first.filledAt()));
            writeStep(node, first);
            move(node, after, first.filledAt());
            yearNode.setProperty(P_LAST_SEQ, next);
            session.save();
            return toRecord(node);
        } catch (ItemExistsException | InvalidItemStateException e) {
            // another request or node took the number first: read the counter again
            session.refresh(false);
            log.debug("[formidable-cases] The reference {} was taken: trying the next one", ref);
        } catch (RepositoryException e) {
            // anything else is not a race: say so, then try again within the bound
            session.refresh(false);
            log.warn("[formidable-cases] A case could not be written as {}: trying again.", ref, e);
        }
        return null;
    }

    @Override
    public Optional<CaseRecord> find(String siteKey, String ref) throws RepositoryException {
        checkSite(siteKey);
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            String path = pathOf(siteKey, ref);
            return session.nodeExists(path) ? Optional.of(toRecord(session.getNode(path))) : Optional.<CaseRecord>empty();
        });
    }

    @Override
    public boolean advance(String siteKey, String ref, int expectedStep, StepEntry entry, Transition after)
            throws RepositoryException {
        checkSite(siteKey);
        synchronized (stepLocks[(ref.hashCode() & 0x7fffffff) % STRIPES]) {
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null,
                    session -> advanceIn(session, siteKey, ref, expectedStep, entry, after));
        }
    }

    /** The body of {@link #advance} in {@code session}: refuses when the step node already exists (the race guard). */
    boolean advanceIn(JCRSessionWrapper session, String siteKey, String ref, int expectedStep, StepEntry entry,
                      Transition after) throws RepositoryException {
        String path = pathOf(siteKey, ref);
        if (!session.nodeExists(path)) {
            return false;
        }
        JCRNodeWrapper node = session.getNode(path);
        CaseRecord current = toRecord(node);
        if (current.status().terminal() || current.currentStep() != expectedStep || node.hasNode(stepName(entry.index()))) {
            return false;
        }
        try {
            writeStep(node, entry);
            move(node, after, entry.filledAt());
            session.save();
            return true;
        } catch (ItemExistsException | InvalidItemStateException e) {
            // the same step was written by another node of a cluster at the same time
            session.refresh(false);
            return false;
        }
    }

    @Override
    public List<StepEntry> steps(String siteKey, String ref) throws RepositoryException {
        checkSite(siteKey);
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            String path = pathOf(siteKey, ref);
            List<StepEntry> steps = new ArrayList<>();
            if (!session.nodeExists(path)) {
                return steps;
            }
            NodeIterator children = session.getNode(path).getNodes();
            while (children.hasNext()) {
                JCRNodeWrapper child = (JCRNodeWrapper) children.nextNode();
                if (child.isNodeType(TYPE_STEP)) {
                    steps.add(toStep(child));
                }
            }
            steps.sort(Comparator.comparingInt(StepEntry::index));
            return steps;
        });
    }

    @Override
    public List<CaseRecord> startedBy(String siteKey, String applicant, int limit) throws RepositoryException {
        checkSite(siteKey);
        if (applicant == null || applicant.isBlank() || applicant.length() > MAX_NAME) {
            return List.of();
        }
        String where = "[" + P_APPLICANT + "] = '" + literal(applicant) + "'";
        return list(siteKey, where, limit);
    }

    @Override
    public List<CaseRecord> waitingFor(String siteKey, Collection<String> groups, int limit) throws RepositoryException {
        checkSite(siteKey);
        List<String> clauses = new ArrayList<>();
        for (String group : groups) {
            if (group != null && GROUP.matcher(group).matches()) {
                clauses.add("[" + P_GROUP + "] = '" + literal(group) + "'");
            }
        }
        if (clauses.isEmpty()) {
            return List.of();
        }
        return list(siteKey, "(" + String.join(" OR ", clauses) + ")", limit);
    }

    /**
     * The live workspace is served by a provider that refuses bound variables, so a value goes in as an escaped
     * literal: only values the platform or this module produced reach it (a user name, a group name checked against a
     * pattern), with the quotes doubled.
     */
    private List<CaseRecord> list(String siteKey, String where, int limit) throws RepositoryException {
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            List<CaseRecord> cases = new ArrayList<>();
            if (!session.nodeExists(folderPath(siteKey))) {
                return cases;
            }
            Query query = session.getWorkspace().getQueryManager().createQuery("SELECT * FROM [" + TYPE_CASE
                    + "] WHERE ISDESCENDANTNODE('" + folderPath(siteKey) + "') AND " + where + " ORDER BY [" + P_CREATED
                    + "] DESC", Query.JCR_SQL2);
            query.setLimit(Math.max(1, limit));
            Iterator<?> nodes = query.execute().getNodes();
            while (nodes.hasNext()) {
                cases.add(toRecord((JCRNodeWrapper) nodes.next()));
            }
            return cases;
        });
    }

    private static void writeStep(JCRNodeWrapper caseNode, StepEntry entry) throws RepositoryException {
        JCRNodeWrapper step = caseNode.addNode(stepName(entry.index()), TYPE_STEP);
        step.setProperty(P_INDEX, entry.index());
        step.setProperty(P_BY, entry.filledBy());
        step.setProperty(P_AT, calendarOf(entry.filledAt()));
        step.setProperty(P_FORM, entry.formId() == null ? "" : entry.formId());
        step.setProperty(P_VALUES, valuesToJson(entry.values()).toString());
        if (!entry.decision().isEmpty()) {
            step.setProperty(P_DECISION, entry.decision());
        }
        if (!entry.comment().isEmpty()) {
            step.setProperty(P_COMMENT, entry.comment());
        }
        step.setProperty(P_VISIBLE, entry.applicantVisible());
    }

    private static void move(JCRNodeWrapper node, Transition after, Instant now) throws RepositoryException {
        node.setProperty(P_STATUS, after.status().code());
        node.setProperty(P_CURRENT, after.currentStep());
        setOrRemove(node, P_GROUP, after.waitingGroup());
        setOrRemove(node, P_PAGE, after.waitingPage());
        node.setProperty(P_UPDATED, calendarOf(now));
    }

    private static void setOrRemove(JCRNodeWrapper node, String property, String value) throws RepositoryException {
        if (value == null || value.isEmpty()) {
            if (node.hasProperty(property)) {
                node.getProperty(property).remove();
            }
        } else {
            node.setProperty(property, value);
        }
    }

    private static CaseRecord toRecord(JCRNodeWrapper node) throws RepositoryException {
        return new CaseRecord(node.getName(), text(node, P_TYPE), text(node, P_APPLICANT), text(node, P_TITLE),
                CaseStatus.fromCode(text(node, P_STATUS)).orElse(CaseStatus.IN_PROGRESS),
                node.hasProperty(P_CURRENT) ? (int) node.getProperty(P_CURRENT).getLong() : 1,
                text(node, P_GROUP), text(node, P_PAGE), instant(node, P_CREATED), instant(node, P_UPDATED), text(node, P_LANGUAGE));
    }

    private static StepEntry toStep(JCRNodeWrapper node) throws RepositoryException {
        return new StepEntry(node.hasProperty(P_INDEX) ? (int) node.getProperty(P_INDEX).getLong() : 0, text(node, P_BY),
                instant(node, P_AT), text(node, P_FORM), valuesFromJson(text(node, P_VALUES)), text(node, P_DECISION),
                text(node, P_COMMENT), node.hasProperty(P_VISIBLE) && node.getProperty(P_VISIBLE).getBoolean());
    }

    private static String text(JCRNodeWrapper node, String property) throws RepositoryException {
        return node.hasProperty(property) ? node.getProperty(property).getString() : "";
    }

    private static Instant instant(JCRNodeWrapper node, String property) throws RepositoryException {
        return node.hasProperty(property) ? node.getProperty(property).getDate().toInstant() : Instant.EPOCH;
    }

    static JSONObject valuesToJson(Map<String, List<String>> values) {
        JSONObject json = new JSONObject();
        for (Map.Entry<String, List<String>> field : values.entrySet()) {
            json.put(field.getKey(), new JSONArray(field.getValue()));
        }
        return json;
    }

    static Map<String, List<String>> valuesFromJson(String stored) {
        Map<String, List<String>> values = new LinkedHashMap<>();
        if (stored == null || stored.isBlank()) {
            return values;
        }
        try {
            JSONObject json = new JSONObject(stored);
            for (String name : json.keySet()) {
                JSONArray array = json.optJSONArray(name);
                List<String> answers = new ArrayList<>();
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        answers.add(array.optString(i, ""));
                    }
                }
                values.put(name, answers);
            }
        } catch (JSONException e) {
            log.warn("[formidable-cases] The stored answers of a step are not readable JSON and are ignored.");
        }
        return values;
    }

    static String stepName(int index) {
        return "step-" + index;
    }

    private static void checkSite(String siteKey) {
        if (siteKey == null || !SITE_KEY.matcher(siteKey).matches()) {
            throw new IllegalArgumentException("not a site key");
        }
    }

    private static String folderPath(String siteKey) {
        return "/sites/" + siteKey + "/" + FOLDER;
    }

    private static String pathOf(String siteKey, String ref) {
        return folderPath(siteKey) + "/" + CaseRef.yearOf(ref) + "/" + ref;
    }

    private static JCRNodeWrapper folderOf(JCRSessionWrapper session, String siteKey) throws RepositoryException {
        String path = folderPath(siteKey);
        if (session.nodeExists(path)) {
            return session.getNode(path);
        }
        JCRNodeWrapper site = session.getNode("/sites/" + siteKey);
        session.checkout(site);
        try {
            JCRNodeWrapper folder = site.addNode(FOLDER, TYPE_FOLDER);
            // Break ACL inheritance and grant nothing: the site's reader role must not read a case.
            JCRNodeWrapper acl = folder.addNode("j:acl", "jnt:acl");
            acl.setProperty("j:inherit", false);
            session.save();
            return folder;
        } catch (RepositoryException e) {
            // another request created it first
            session.refresh(false);
            if (session.nodeExists(path)) {
                return session.getNode(path);
            }
            throw e;
        }
    }

    private static JCRNodeWrapper childOrCreate(JCRSessionWrapper session, JCRNodeWrapper parent, String name, String type)
            throws RepositoryException {
        if (parent.hasNode(name)) {
            return parent.getNode(name);
        }
        try {
            JCRNodeWrapper child = parent.addNode(name, type);
            session.save();
            return child;
        } catch (RepositoryException e) {
            session.refresh(false);
            if (parent.hasNode(name)) {
                return parent.getNode(name);
            }
            throw e;
        }
    }

    static String literal(String value) {
        return value.replace("'", "''");
    }

    private static Calendar calendarOf(Instant instant) {
        Calendar calendar = new GregorianCalendar(TimeZone.getTimeZone("UTC"));
        calendar.setTimeInMillis(instant.toEpochMilli());
        return calendar;
    }
}
