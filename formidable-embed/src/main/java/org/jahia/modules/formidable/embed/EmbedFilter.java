package org.jahia.modules.formidable.embed;

import org.jahia.services.content.decorator.JCRSiteNode;
import org.jahia.services.render.RenderContext;
import org.jahia.services.render.Resource;
import org.jahia.services.render.filter.AbstractFilter;
import org.jahia.services.render.filter.RenderChain;
import org.jahia.services.render.filter.RenderFilter;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.RepositoryException;
import javax.jcr.Value;
import javax.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;

/**
 * Makes the {@code embed} view of a form safe to frame: it sends {@code Content-Security-Policy: frame-ancestors
 * 'self' <allowed websites>} and gives the page script the allowed websites.
 *
 * <p>The filter runs at priority -3, before Jahia's cache filters (16 and 16.5) and, for the way back, after the
 * static assets filter (0). Its {@code prepare} step therefore runs on every request, a cache hit included, and so
 * does its {@code execute} step, which is why the header and the list of websites are never frozen in a cached page.
 * Its {@code execute} step also puts the scripts and styles Jahia placed before the document into its head. It acts on the main resource of a {@code fmdb:form} rendered
 * with the {@code embed} view and on nothing else: no other page gets a header from this module.</p>
 *
 * <p>Thread-safe: no state.</p>
 */
@Component(service = RenderFilter.class, immediate = true)
public class EmbedFilter extends AbstractFilter {

    static final String VIEW = "embed";
    static final String HEADER = "Content-Security-Policy";
    static final String PROPERTY = "allowedHosts";

    private static final Logger log = LoggerFactory.getLogger(EmbedFilter.class);

    /** Runs outside the cache and after the static assets filter, on forms rendered as HTML. */
    @Activate
    public void activate() {
        setPriority(-3);
        setApplyOnNodeTypes("fmdb:form");
        setApplyOnTemplateTypes("html");
        setSkipOnConfigurations("include,wrapper,option");
    }

    @Override
    public String prepare(RenderContext renderContext, Resource resource, RenderChain chain) {
        if (isEmbed(renderContext, resource)) {
            HttpServletResponse response = renderContext.getResponse();
            if (response != null) {
                response.setHeader(HEADER, EmbedPolicy.mergeFrameAncestors(response.getHeader(HEADER),
                        EmbedPolicy.frameAncestors(allowedHosts(renderContext))));
            }
        }
        return null;
    }

    @Override
    public String execute(String previousOut, RenderContext renderContext, Resource resource, RenderChain chain) {
        if (previousOut == null || !isEmbed(renderContext, resource)) {
            return previousOut;
        }
        String out = previousOut;
        if (out.contains(EmbedPolicy.HOSTS_PLACEHOLDER)) {
            out = out.replace(EmbedPolicy.HOSTS_PLACEHOLDER, EmbedPolicy.hostsAttribute(allowedHosts(renderContext)));
        }
        return EmbedDocument.resourcesIntoHead(out);
    }

    private static boolean isEmbed(RenderContext renderContext, Resource resource) {
        Resource main = renderContext.getMainResource();
        return VIEW.equals(resource.getTemplate()) && main != null && main.getNodePath().equals(resource.getNodePath());
    }

    private static List<String> allowedHosts(RenderContext renderContext) {
        List<String> hosts = new ArrayList<>();
        JCRSiteNode site = renderContext.getSite();
        try {
            if (site != null && site.hasProperty(PROPERTY)) {
                for (Value value : site.getProperty(PROPERTY).getValues()) {
                    hosts.add(value.getString());
                }
            }
        } catch (RepositoryException e) {
            // an unreadable list is an empty list: only the site itself may frame the form
            log.warn("The websites allowed to embed the forms of {} could not be read", site.getPath(), e);
            hosts.clear();
        }
        return hosts;
    }
}
