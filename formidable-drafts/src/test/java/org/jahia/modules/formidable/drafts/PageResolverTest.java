package org.jahia.modules.formidable.drafts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PageResolverTest {

    @Test
    void aPublicPathBecomesALivePathInfo() {
        assertEquals("/render/live/en/sites/forms/home/contact.html",
                PageResolver.pathInfoOf("/en/sites/forms/home/contact.html", ""));
        assertEquals("/render/live/fr/vanity-page", PageResolver.pathInfoOf("/fr/vanity-page", null));
    }

    @Test
    void theContextPathIsStripped() {
        assertEquals("/render/live/en/sites/forms/home.html", PageResolver.pathInfoOf("/jahia/en/sites/forms/home.html", "/jahia"));
    }

    @Test
    void aRenderServletPathKeepsItsWorkspace() {
        assertEquals("/render/live/en/sites/forms/home.html", PageResolver.pathInfoOf("/cms/render/live/en/sites/forms/home.html", ""));
    }
}
