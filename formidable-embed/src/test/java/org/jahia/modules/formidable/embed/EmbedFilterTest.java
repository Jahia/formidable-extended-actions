package org.jahia.modules.formidable.embed;

import org.jahia.services.content.JCRPropertyWrapper;
import org.jahia.services.content.JCRValueWrapper;
import org.jahia.services.content.decorator.JCRSiteNode;
import org.jahia.services.render.RenderContext;
import org.jahia.services.render.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpServletResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmbedFilterTest {

    private static final String FORM = "/sites/s/contents/forms/f";
    private static final String CSP = "Content-Security-Policy";

    private final EmbedFilter filter = new EmbedFilter();
    private RenderContext context;
    private HttpServletResponse response;
    private JCRSiteNode site;

    @BeforeEach
    void setUp() {
        context = mock(RenderContext.class);
        response = mock(HttpServletResponse.class);
        site = mock(JCRSiteNode.class);
        when(context.getResponse()).thenReturn(response);
        when(context.getSite()).thenReturn(site);
    }

    private Resource resource(String path, String template) {
        Resource resource = mock(Resource.class);
        when(resource.getNodePath()).thenReturn(path);
        when(resource.getTemplate()).thenReturn(template);
        return resource;
    }

    private void hosts(String... values) throws Exception {
        JCRValueWrapper[] all = new JCRValueWrapper[values.length];
        for (int i = 0; i < values.length; i++) {
            all[i] = mock(JCRValueWrapper.class);
            when(all[i].getString()).thenReturn(values[i]);
        }
        JCRPropertyWrapper property = mock(JCRPropertyWrapper.class);
        when(property.getValues()).thenReturn(all);
        when(site.hasProperty(EmbedFilter.PROPERTY)).thenReturn(true);
        when(site.getProperty(EmbedFilter.PROPERTY)).thenReturn(property);
    }

    @Test
    void theEmbedViewOfTheMainResourceGetsTheHeader() throws Exception {
        Resource main = resource(FORM, "embed");
        when(context.getMainResource()).thenReturn(main);
        hosts("https://www.example.com", "bad value");
        assertNull(filter.prepare(context, main, null));
        verify(response).setHeader(CSP, "frame-ancestors 'self' https://www.example.com");
    }

    @Test
    void anExistingPolicyKeepsItsOtherDirectives() throws Exception {
        Resource main = resource(FORM, "embed");
        when(context.getMainResource()).thenReturn(main);
        when(response.getHeader(CSP)).thenReturn("default-src 'self'; Frame-Ancestors *");
        hosts("https://www.example.com");
        filter.prepare(context, main, null);
        verify(response).setHeader(CSP, "default-src 'self'; frame-ancestors 'self' https://www.example.com");
    }

    @Test
    void withNoHostOnlyTheSiteItselfMayFrame() {
        Resource main = resource(FORM, "embed");
        when(context.getMainResource()).thenReturn(main);
        filter.prepare(context, main, null);
        verify(response).setHeader(CSP, "frame-ancestors 'self'");
    }

    @Test
    void anotherViewOfTheFormGetsNoHeader() {
        Resource main = resource(FORM, "default");
        when(context.getMainResource()).thenReturn(main);
        filter.prepare(context, main, null);
        verify(response, never()).setHeader(anyString(), anyString());
    }

    @Test
    void anEmbedViewThatIsNotTheMainResourceGetsNoHeader() {
        Resource main = resource("/sites/s/home", "default");
        Resource embed = resource(FORM, "embed");
        when(context.getMainResource()).thenReturn(main);
        filter.prepare(context, embed, null);
        verify(response, never()).setHeader(anyString(), anyString());
    }

    @Test
    void executeFillsTheHostsAndPutsResourcesInTheHead() throws Exception {
        Resource main = resource(FORM, "embed");
        when(context.getMainResource()).thenReturn(main);
        hosts("http://localhost:9000");
        String html = "<script src=\"x.js\"></script><!DOCTYPE html><html><head><meta name=\"fmdbemb-hosts\" content=\""
                + EmbedPolicy.HOSTS_PLACEHOLDER + "\"></head></html>";
        assertEquals("<!DOCTYPE html><html><head><script src=\"x.js\"></script><meta name=\"fmdbemb-hosts\" "
                + "content=\"http://localhost:9000\"></head></html>", filter.execute(html, context, main, null));
    }

    @Test
    void executeLeavesAnotherViewUntouched() {
        Resource main = resource(FORM, "default");
        when(context.getMainResource()).thenReturn(main);
        String html = "<b></b><!DOCTYPE html><html><head></head></html>";
        assertEquals(html, filter.execute(html, context, main, null));
    }
}
