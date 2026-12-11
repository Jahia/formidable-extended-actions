package org.jahia.modules.formidable.cases;

import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRTemplate;
import org.jahia.services.content.decorator.JCRGroupNode;
import org.jahia.services.content.decorator.JCRUserNode;
import org.jahia.services.usermanager.JahiaGroupManagerService;
import org.jahia.services.usermanager.JahiaUser;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * {@link GroupDirectory} on the platform's user and group services. Reads only; the system session it uses to list a
 * group's members never writes and never leaves the call.
 *
 * <p>Threading: a stateless singleton.</p>
 */
@Component(service = GroupDirectory.class, immediate = true)
public class JahiaGroupDirectory implements GroupDirectory {

    private static final String DEFAULT_WORKSPACE = "default";
    private static final Logger log = LoggerFactory.getLogger(JahiaGroupDirectory.class);
    private static final String EMAIL = "j:email";

    private JahiaGroupManagerService groups;
    private JahiaUserManagerService users;

    /** @param groups the platform's group service */
    @Reference
    public void setGroups(JahiaGroupManagerService groups) {
        this.groups = groups;
    }

    /** @param users the platform's user service */
    @Reference
    public void setUsers(JahiaUserManagerService users) {
        this.users = users;
    }

    @Override
    public Actor actorOf(JahiaUser user, String siteKey) {
        if (user == null || JahiaUserManagerService.isGuest(user)) {
            return new Actor(null, Set.of());
        }
        List<String> paths = user.getLocalPath() == null ? null : groups.getMembershipByPath(user.getLocalPath());
        return Actor.resolved(user.getUsername(), paths, siteKey, this::globalGroupExists);
    }

    private boolean globalGroupExists(String name) {
        try {
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, DEFAULT_WORKSPACE, null,
                    session -> groups.lookupGroup(null, name, session) != null);
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-cases] A global group could not be looked up: the site's group of that name is not used.", e);
            return true;
        }
    }

    @Override
    public List<String> emailsOfGroup(String siteKey, String group, int max) {
        try {
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, DEFAULT_WORKSPACE, null, session -> {
                JCRGroupNode node = groups.lookupGroup(null, group, session);
                if (node == null && siteKey != null && !siteKey.isBlank()) {
                    node = groups.lookupGroup(siteKey, group, session);
                }
                List<String> addresses = new ArrayList<>();
                if (node == null) {
                    return addresses;
                }
                Set<String> seen = new HashSet<>();
                for (JCRUserNode member : node.getRecursiveUserMembers()) {
                    if (addresses.size() >= max) {
                        break;
                    }
                    Optional<String> address = address(member);
                    if (address.isPresent() && seen.add(address.get().toLowerCase(java.util.Locale.ROOT))) {
                        addresses.add(address.get());
                    }
                }
                return addresses;
            });
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-cases] The members of a group could not be listed: no e-mail for it.", e);
            return List.of();
        }
    }

    @Override
    public Optional<String> emailOfUser(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        try {
            return JCRTemplate.getInstance().doExecuteWithSystemSessionAsUser(null, DEFAULT_WORKSPACE, null, (JCRSessionWrapper session) -> {
                JCRUserNode user = users.lookupUser(username, session);
                return user == null ? Optional.<String>empty() : address(user);
            });
        } catch (RepositoryException | RuntimeException e) {
            log.warn("[formidable-cases] A user's address could not be read: no e-mail for the user.", e);
            return Optional.empty();
        }
    }

    private static Optional<String> address(JCRUserNode user) {
        String value = user.getPropertyAsString(EMAIL);
        return value == null ? Optional.empty() : EmailAddress.parse(value);
    }
}
