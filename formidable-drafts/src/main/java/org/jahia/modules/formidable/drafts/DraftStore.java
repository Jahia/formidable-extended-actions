package org.jahia.modules.formidable.drafts;

import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.json.JSONException;
import org.json.JSONObject;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.InvalidItemStateException;
import javax.jcr.RepositoryException;
import javax.jcr.query.Query;
import javax.jcr.query.QueryResult;
import javax.jcr.NodeIterator;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.regex.Pattern;

/**
 * Where the drafts live: {@code /sites/<site>/formidable-drafts/<first two hex of the key>/<key>}, in the {@code live}
 * workspace, as nodes of type {@code fmdbdr:draft}.
 *
 * <p><b>Why a system session, and why it is the exception that CLAUDE.md rule 1 allows.</b> A draft is written by a
 * visitor on a node the visitor does not own and cannot read: a guest has no JCR right at all on the site's content,
 * and a signed-in visitor holds the reader role, which grants {@code jcr:read_live} and nothing that writes. The
 * session therefore cannot be the caller's. The system session is used under three conditions, all enforced by the
 * caller ({@link DraftServlet}) before it gets here: the request passed the security-filter scope, the form was read
 * through the <em>caller's own</em> live session (so a visitor who cannot see the form cannot save a draft for it), and
 * the module is enabled on the form's site. The store writes only the draft node and its two folders, never anything
 * the visitor sent as a path: names are SHA-256 hex digests built here.</p>
 *
 * <p><b>Why live and unpublished.</b> A draft is visitor data (rule 2's exception, like a vote): written straight to
 * {@code live}, never to {@code default}, never published, so an editor publishing the site neither copies nor erases
 * it ({@code j:originWS=live}). <b>Who can read it.</b> The folder breaks ACL inheritance at creation and grants
 * nothing, so the site's reader role, authors and site administrators see nothing; only the system session and root
 * do. The folder is not {@code formidable-results}, the only tree Results, the exports and Analytics read.</p>
 *
 * <p>Stateless; every call opens its own session and no session crosses threads. Thread-safe.</p>
 */
@Component(service = DraftStore.class, immediate = true)
public class DraftStore {

    private static final Logger log = LoggerFactory.getLogger(DraftStore.class);

    /** The folder under the site node. */
    public static final String FOLDER = "formidable-drafts";
    static final String LIVE = "live";
    static final String TYPE_FOLDER = "fmdbdr:draftsFolder";
    static final String TYPE_BUCKET = "fmdbdr:bucket";
    static final String TYPE_DRAFT = "fmdbdr:draft";
    private static final String P_FORM = "formId";
    private static final String P_KIND = "kind";
    private static final String P_VALUES = "values";
    private static final String P_SAVED = "savedAt";
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern SITE_KEY = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    /** Always three fractional digits: Instant.toString drops them when the millis are zero, which the query parser refuses. */
    private static final DateTimeFormatter ISO_MILLIS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);
    private static final int PURGE_BATCH = 500;
    private static final int PURGE_MAX_BATCHES = 40;

    /**
     * A stored draft.
     *
     * @param formId  the form it belongs to
     * @param kind    {@code user} or {@code guest}
     * @param values  the answers
     * @param savedAt the last save
     */
    public record Draft(String formId, String kind, JSONObject values, Instant savedAt) {
    }

    /**
     * Creates or replaces the draft of that key, and stamps it.
     *
     * @param siteKey the form's site
     * @param key     the draft key ({@link DraftToken#key} or {@link DraftToken#userKey})
     * @param draft   what to store
     * @throws RepositoryException when the repository refuses the write
     */
    public void save(String siteKey, String key, Draft draft) throws RepositoryException {
        checkNames(siteKey, key);
        JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            JCRNodeWrapper folder = folderOf(session, siteKey);
            JCRNodeWrapper bucket = childOrCreate(session, folder, key.substring(0, 2), TYPE_BUCKET);
            try {
                write(session, bucket, key, draft);
            } catch (RepositoryException e) {
                // two saves of the same draft raced: the other one created the node, so write again on what it saved
                session.refresh(false);
                write(session, bucket, key, draft);
            }
            return null;
        });
    }

    private static void write(JCRSessionWrapper session, JCRNodeWrapper bucket, String key, Draft draft) throws RepositoryException {
        // the mandatory properties are set before the first save of a new node
        JCRNodeWrapper node = bucket.hasNode(key) ? bucket.getNode(key) : bucket.addNode(key, TYPE_DRAFT);
        node.setProperty(P_FORM, draft.formId());
        node.setProperty(P_KIND, draft.kind());
        node.setProperty(P_VALUES, draft.values().toString());
        node.setProperty(P_SAVED, calendarOf(draft.savedAt()));
        session.save();
    }

    /**
     * @param siteKey the form's site
     * @param key     the draft key
     * @return the draft, or empty when there is none or it cannot be read
     * @throws RepositoryException when the repository cannot be read
     */
    public Optional<Draft> find(String siteKey, String key) throws RepositoryException {
        checkNames(siteKey, key);
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            String path = pathOf(siteKey, key);
            if (!session.nodeExists(path)) {
                return Optional.<Draft>empty();
            }
            JCRNodeWrapper node = session.getNode(path);
            try {
                return Optional.of(new Draft(node.getProperty(P_FORM).getString(), node.getProperty(P_KIND).getString(),
                        new JSONObject(node.hasProperty(P_VALUES) ? node.getProperty(P_VALUES).getString() : "{}"),
                        node.getProperty(P_SAVED).getDate().toInstant()));
            } catch (JSONException e) {
                log.warn("[formidable-drafts] A stored draft is not readable JSON and is ignored: {}", path);
                return Optional.<Draft>empty();
            }
        });
    }

    /**
     * Deletes the draft of that key, when there is one.
     *
     * @param siteKey the form's site
     * @param key     the draft key
     * @return whether a draft was deleted
     * @throws RepositoryException when the repository refuses the delete
     */
    public boolean delete(String siteKey, String key) throws RepositoryException {
        checkNames(siteKey, key);
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            String path = pathOf(siteKey, key);
            if (!session.nodeExists(path)) {
                return false;
            }
            session.getNode(path).remove();
            session.save();
            return true;
        });
    }

    /**
     * @param siteKey   the form's site
     * @param formId    the form
     * @param limit     the count to stop at
     * @param notBefore drafts saved before this instant (expired, waiting for the cleanup) are not counted
     * @return how many drafts the form has on that site, at most {@code limit}
     * @throws RepositoryException when the query fails
     */
    public int count(String siteKey, String formId, int limit, Instant notBefore) throws RepositoryException {
        checkSite(siteKey);
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            if (!session.nodeExists(folderPath(siteKey))) {
                return 0;
            }
            Query query = session.getWorkspace().getQueryManager().createQuery(countQuery(siteKey, formId, notBefore), Query.JCR_SQL2);
            query.setLimit(limit);
            NodeIterator nodes = query.execute().getNodes();
            // the provider may know the size without walking the rows; otherwise the walk stops at the limit
            long size = nodes.getSize();
            if (size >= 0) {
                return (int) Math.min(size, limit);
            }
            int count = 0;
            while (count < limit && nodes.hasNext()) {
                nodes.nextNode();
                count++;
            }
            return count;
        });
    }

    /**
     * The query {@link #count} runs. The form id is an escaped literal because the live workspace is served by a
     * provider that refuses bound variables, and {@code formId} must be an indexed property (a property declared
     * {@code indexed=no} in the CND is invisible to a query, so the count would always be 0).
     *
     * @param siteKey the form's site
     * @param formId  the form
     * @param notBefore drafts saved before this instant are left out
     * @return the JCR-SQL2 statement
     */
    static String countQuery(String siteKey, String formId, Instant notBefore) {
        checkSite(siteKey);
        return "SELECT [jcr:uuid] FROM [" + TYPE_DRAFT + "] WHERE ISDESCENDANTNODE('" + folderPath(siteKey) + "') AND ["
                + P_FORM + "] = '" + literal(formId) + "' AND ["
                + P_SAVED + "] >= CAST('" + isoMillis(notBefore) + "' AS DATE)";
    }

    /**
     * Deletes every draft last saved before the cutoff, on every site, in batches.
     *
     * @param cutoff drafts saved before this instant are deleted
     * @return how many were deleted
     * @throws RepositoryException when the query or a delete fails
     */
    public int purge(Instant cutoff) throws RepositoryException {
        return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, LIVE, null, session -> {
            int deleted = 0;
            for (int batch = 0; batch < PURGE_MAX_BATCHES; batch++) {
                Query query = session.getWorkspace().getQueryManager().createQuery(
                        "SELECT * FROM [" + TYPE_DRAFT + "] WHERE ISDESCENDANTNODE('/sites') AND [" + P_SAVED + "] < CAST('" + isoMillis(cutoff) + "' AS DATE)",
                        Query.JCR_SQL2);
                query.setLimit(PURGE_BATCH);
                QueryResult result = query.execute();
                List<String> paths = new ArrayList<>();
                NodeIterator nodes = result.getNodes();
                while (nodes.hasNext()) {
                    paths.add(nodes.nextNode().getPath());
                }
                deleted += purgeBatch(session, paths);
                if (paths.size() < PURGE_BATCH) {
                    break;
                }
            }
            return deleted;
        });
    }

    /**
     * Deletes the drafts at those paths in one save. On a cluster another node may delete the same node between the
     * existence check and the save: the save then fails with {@link InvalidItemStateException}, the batch is dropped
     * (the session is refreshed, so nothing stale is left to save) and the next batch goes on; what this batch left is
     * found by the query of the next batch or of the next cleanup.
     *
     * @param session the system session
     * @param paths   the draft paths of the batch
     * @return how many drafts this batch deleted, 0 when another node won the race
     * @throws RepositoryException when the repository refuses for another reason
     */
    static int purgeBatch(javax.jcr.Session session, List<String> paths) throws RepositoryException {
        int removed = 0;
        try {
            for (String path : paths) {
                if (session.nodeExists(path)) {
                    session.getNode(path).remove();
                    removed++;
                }
            }
            session.save();
            return removed;
        } catch (InvalidItemStateException e) {
            log.debug("[formidable-drafts] Another node changed a draft of the batch, the batch is dropped: {}", e.getMessage());
            session.refresh(false);
            return 0;
        }
    }

    private static void checkSite(String siteKey) {
        if (!SITE_KEY.matcher(siteKey).matches()) {
            throw new IllegalArgumentException("not a site key");
        }
    }

    private static void checkNames(String siteKey, String key) {
        checkSite(siteKey);
        if (!KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("not a draft key");
        }
    }

    private static String folderPath(String siteKey) {
        return "/sites/" + siteKey + "/" + FOLDER;
    }

    private static String pathOf(String siteKey, String key) {
        return folderPath(siteKey) + "/" + key.substring(0, 2) + "/" + key;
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
            // Break ACL inheritance and grant nothing: the site's reader role must not read a draft.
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

    /** The live workspace is served by a provider that refuses bound variables: a value goes in as an escaped literal. */
    /** @param instant a moment @return it as {@code yyyy-MM-ddTHH:mm:ss.SSSZ}, always with the three fractional digits */
    static String isoMillis(Instant instant) {
        return ISO_MILLIS.format(instant);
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
