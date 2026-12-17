<%@ page language="java" contentType="text/html;charset=UTF-8" %>
<%@ taglib prefix="template" uri="http://www.jahia.org/tags/templateLib" %>
<%@ taglib prefix="c" uri="http://java.sun.com/jsp/jstl/core" %>
<%@ taglib prefix="fn" uri="http://java.sun.com/jsp/jstl/functions" %>
<%@ page import="org.jahia.osgi.BundleUtils" %>
<%@ page import="org.jahia.modules.formidable.cases.CaseViews" %>
<%@ page import="org.jahia.services.content.JCRNodeWrapper" %>
<%@ page import="org.jahia.services.render.RenderContext" %>
<%--@elvariable id="currentNode" type="org.jahia.services.content.JCRNodeWrapper"--%>
<%--@elvariable id="renderContext" type="org.jahia.services.render.RenderContext"--%>
<%-- The Case summary field (formidable-cases): the hidden field that carries the case reference of a step after the first, and
     the earlier steps the user may read. Everything is decided by CaseViews on the server for the user of the request: this
     page only prints the model, escaped. The view is never cached (cache.expiration=0 in caseSummary.properties). --%>
<template:addResources type="css" resources="formidable-cases.css"/>
<%
    RenderContext context = (RenderContext) request.getAttribute("renderContext");
    CaseViews views = BundleUtils.getOsgiService(CaseViews.class, null);
    if (views == null) {
        return; // the module is stopping or not started: render nothing
    }
    request.setAttribute("fmdbcsAuthoring", views.text(context.getMainResourceLocale(), "summary.authoring"));
    request.setAttribute("fmdbcsWarning", context.isEditMode()
            ? views.authoringWarning((JCRNodeWrapper) request.getAttribute("currentNode"), context.getMainResourceLocale()) : "");
%>
<c:choose>
    <c:when test="${renderContext.editMode}">
        <div class="fmdbcs-authoring">${fn:escapeXml(fmdbcsAuthoring)}</div>
        <c:if test="${not empty fmdbcsWarning}"><div class="fmdbcs-authoring" role="alert">${fn:escapeXml(fmdbcsWarning)}</div></c:if>
    </c:when>
    <c:otherwise>
        <%
            request.setAttribute("fmdbcsView", views.summary(request, (JCRNodeWrapper) request.getAttribute("currentNode"),
                    context.getUser(), context.getMainResourceLocale()));
        %>
        <c:set var="view" value="${fmdbcsView}"/>
        <c:choose>
            <c:when test="${view.kind eq 'ALLOWED'}">
                <input type="hidden" name="${fn:escapeXml(currentNode.name)}" value="${fn:escapeXml(view.ref)}"/>
                <c:if test="${not empty view.steps}">
                    <section class="fmdbcs-summary" aria-label="${fn:escapeXml(view.heading)}">
                        <p class="fmdbcs-heading">${fn:escapeXml(view.heading)}</p>
                        <ol class="fmdbcs-steps">
                            <c:forEach items="${view.steps}" var="step">
                                <li class="fmdbcs-step">
                                    <p class="fmdbcs-step-title">${step.index}. ${fn:escapeXml(step.by)}, ${fn:escapeXml(step.when)}</p>
                                    <c:if test="${not empty step.decision}">
                                        <p class="fmdbcs-decision">${fn:escapeXml(step.decision)}<c:if test="${not empty step.comment}">: ${fn:escapeXml(step.comment)}</c:if></p>
                                    </c:if>
                                    <dl class="fmdbcs-answers">
                                        <c:forEach items="${step.answers}" var="answer">
                                            <dt>${fn:escapeXml(answer.label)}</dt>
                                            <dd>${fn:escapeXml(answer.value)}</dd>
                                        </c:forEach>
                                    </dl>
                                </li>
                            </c:forEach>
                        </ol>
                    </section>
                </c:if>
            </c:when>
            <c:when test="${view.kind eq 'REFUSED'}">
                <p class="fmdbcs-refused" role="alert">${fn:escapeXml(view.message)}</p>
            </c:when>
        </c:choose>
    </c:otherwise>
</c:choose>
