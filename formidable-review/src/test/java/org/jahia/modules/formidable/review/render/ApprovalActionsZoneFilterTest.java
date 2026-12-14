package org.jahia.modules.formidable.review.render;

import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.render.RenderContext;
import org.jahia.services.render.RenderException;
import org.jahia.services.render.Resource;
import org.junit.jupiter.api.Test;

import javax.jcr.RepositoryException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The zone is added under the form in edit mode only, and a failure never breaks the form's own output. */
class ApprovalActionsZoneFilterTest {

    private static final String FORM_OUT = "<form>the form</form>";
    private static final String ZONE_OUT = "<aside>zone</aside>";
    private static final String FORM_PATH = "/sites/shop/contents/forms/register";

    /** Records what it was asked to render instead of calling the render service. */
    private static final class Recording extends ApprovalActionsZoneFilter {
        final List<Resource> rendered = new ArrayList<>();
        String answer = ZONE_OUT;
        RenderException failure;

        @Override
        String render(Resource zone, RenderContext renderContext) throws RenderException {
            rendered.add(zone);
            if (failure != null) {
                throw failure;
            }
            return answer;
        }
    }

    private static RenderContext context(boolean editMode) {
        RenderContext context = mock(RenderContext.class);
        when(context.isEditMode()).thenReturn(editMode);
        return context;
    }

    private static Resource formResource(boolean withList) throws RepositoryException {
        JCRNodeWrapper form = mock(JCRNodeWrapper.class);
        when(form.getPath()).thenReturn(FORM_PATH);
        when(form.getCanonicalPath()).thenReturn(FORM_PATH);
        when(form.hasNode("approvalActions")).thenReturn(withList);
        Resource resource = mock(Resource.class);
        when(resource.getNode()).thenReturn(form);
        when(resource.getTemplate()).thenReturn("default");
        return resource;
    }

    @Test
    void editModeAppendsTheZoneRenderedWithItsView() throws RepositoryException {
        Recording filter = new Recording();
        String out = filter.execute(FORM_OUT, context(true), formResource(true), null);
        assertEquals(FORM_OUT + ZONE_OUT, out);
        assertEquals(1, filter.rendered.size());
        Resource zone = filter.rendered.get(0);
        assertEquals(FORM_PATH, zone.getNode().getPath());
        assertEquals("hidden.approvalZone", zone.getTemplate());
        assertEquals("html", zone.getTemplateType());
        assertEquals(Resource.CONFIGURATION_MODULE, zone.getContextConfiguration());
    }

    @Test
    void previewAndLiveAreLeftUnchanged() throws RepositoryException {
        Recording filter = new Recording();
        assertEquals(FORM_OUT, filter.execute(FORM_OUT, context(false), formResource(true), null));
        assertTrue(filter.rendered.isEmpty());
    }

    @Test
    void aFormWithoutTheListIsLeftUnchanged() throws RepositoryException {
        Recording filter = new Recording();
        assertEquals(FORM_OUT, filter.execute(FORM_OUT, context(true), formResource(false), null));
        assertTrue(filter.rendered.isEmpty());
    }

    @Test
    void aFailingViewKeepsTheForm() throws RepositoryException {
        Recording filter = new Recording();
        filter.failure = new RenderException("view missing");
        assertEquals(FORM_OUT, filter.execute(FORM_OUT, context(true), formResource(true), null));
    }

    @Test
    void anEmptyRenderKeepsTheForm() throws RepositoryException {
        Recording filter = new Recording();
        filter.answer = null;
        assertEquals(FORM_OUT, filter.execute(FORM_OUT, context(true), formResource(true), null));
    }

    @Test
    void theZoneRenderItselfIsLeftAsItIs() throws RepositoryException {
        Recording filter = new Recording();
        Resource zone = formResource(true);
        when(zone.getTemplate()).thenReturn("hidden.approvalZone");
        assertEquals(ZONE_OUT, filter.execute(ZONE_OUT, context(true), zone, null));
        assertTrue(filter.rendered.isEmpty());
    }

    @Test
    void noOutputStaysNoOutput() throws RepositoryException {
        assertNull(new Recording().execute(null, context(true), formResource(true), null));
    }
}
