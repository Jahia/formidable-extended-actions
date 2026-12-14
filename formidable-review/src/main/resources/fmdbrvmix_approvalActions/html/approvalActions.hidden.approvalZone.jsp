<%@ page contentType="text/html; charset=UTF-8" language="java" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="template" uri="http://www.jahia.org/tags/templateLib" %>
<%--@elvariable id="currentNode" type="org.jahia.services.content.JCRNodeWrapper"--%>
<%--@elvariable id="renderContext" type="org.jahia.services.render.RenderContext"--%>
<%-- Asked by ApprovalActionsZoneFilter on a form with the approval switch on, in edit mode. The module tag gives the
     list its own Page Builder box, so the create button of the zone adds the new action to the list, not to the form. --%>
<c:if test="${renderContext.editMode and currentNode.hasNode('approvalActions')}">
    <template:module path="approvalActions" view="hidden.authoring"/>
</c:if>
