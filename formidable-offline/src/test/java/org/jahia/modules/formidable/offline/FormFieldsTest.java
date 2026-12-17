package org.jahia.modules.formidable.offline;

import org.jahia.services.content.JCRNodeWrapper;
import org.junit.jupiter.api.Test;

import javax.jcr.RepositoryException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormFieldsTest {

    private static FakeNodes.Builder node(String name, String... types) {
        return new FakeNodes.Builder(name, name, types);
    }

    private static JCRNodeWrapper formOf(JCRNodeWrapper... fields) {
        FakeNodes.Builder holder = node("fields", FormFields.CONTAINER);
        for (JCRNodeWrapper field : fields) {
            holder.child(field);
        }
        return node("form").withFields().child(holder.build()).build();
    }

    @Test
    void aFormWithoutFieldsHasNoSensitiveName() throws RepositoryException {
        assertTrue(FormFields.sensitive(node("form").build()).isEmpty());
    }

    @Test
    void aSensitiveFieldIsListedAndAPlainOneIsNot() throws RepositoryException {
        JCRNodeWrapper form = formOf(node("email").build(), node("pin", FormFields.SENSITIVE).build());
        assertEquals(List.of("pin"), List.copyOf(FormFields.sensitive(form)));
    }

    @Test
    void theFieldsOfAStepAndOfAFieldsetAreWalked() throws RepositoryException {
        JCRNodeWrapper fieldset = node("group", FormFields.CONTAINER).child(node("iban", FormFields.SENSITIVE).build()).build();
        JCRNodeWrapper step = node("step1", FormFields.CONTAINER).child(node("name").build()).child(fieldset)
                .child(node("password", FormFields.SENSITIVE).build()).build();
        JCRNodeWrapper step2 = node("step2", FormFields.CONTAINER).child(node("ssn", FormFields.SENSITIVE).build()).build();
        assertEquals(List.of("iban", "password", "ssn"), List.copyOf(FormFields.sensitive(formOf(step, step2))));
    }

    @Test
    void aConfidentialMixinFieldIsSensitiveBecauseItDeclaresTheMarker() throws RepositoryException {
        // the Sensitive switch of formidable-confidential adds fmdbmix:sensitiveField to the field: isNodeType sees it
        JCRNodeWrapper form = formOf(node("secret", FormFields.SENSITIVE, "fmdbcfmix:sensitive").build());
        assertEquals(List.of("secret"), List.copyOf(FormFields.sensitive(form)));
    }

    @Test
    void theChildrenOfAFieldThatIsNotAContainerAreNotWalked() throws RepositoryException {
        JCRNodeWrapper field = node("text").child(node("hidden-action", FormFields.SENSITIVE).build()).build();
        assertTrue(FormFields.sensitive(formOf(field)).isEmpty());
    }
}
