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
<%-- The My applications component (formidable-cases): the signed-in user's cases and the cases waiting for their groups.
     CaseViews decides what the user may see; this page prints the model, escaped. Never cached (cache.expiration=0 in
     myApplications.properties): the output is per user and per ?case= reference. --%>
<template:addResources type="css" resources="formidable-cases.css"/>
<%
    RenderContext context = (RenderContext) request.getAttribute("renderContext");
    CaseViews views = BundleUtils.getOsgiService(CaseViews.class, null);
    if (views == null) {
        return; // the module is stopping or not started: render nothing
    }
    JCRNodeWrapper node = (JCRNodeWrapper) request.getAttribute("currentNode");
    request.setAttribute("fmdbcsApps", views.applications(request, response, node, node.getSession(), context.getUser(),
            context.getMainResourceLocale()));
%>
<c:set var="apps" value="${fmdbcsApps}"/>
<c:set var="t" value="${apps.labels}"/>
<section class="fmdbcs-applications">
    <c:set var="title" value="${currentNode.properties['jcr:title'].string}"/>
    <c:if test="${not empty title}"><h2 class="fmdbcs-title">${fn:escapeXml(title)}</h2></c:if>
    <c:choose>
        <c:when test="${not apps.signedIn}">
            <p class="fmdbcs-notice">${fn:escapeXml(t['applications.signIn'])}</p>
        </c:when>
        <c:when test="${t['failed'] eq 'true'}">
            <p class="fmdbcs-refused" role="alert">${fn:escapeXml(t['applications.error'])}</p>
        </c:when>
        <c:otherwise>
            <c:if test="${not empty apps.detail}">
                <div class="fmdbcs-detail">
                    <h3>${fn:escapeXml(t['applications.detail'])} ${fn:escapeXml(apps.detail.ref)} (${fn:escapeXml(apps.detail.status)})</h3>
                    <ol class="fmdbcs-steps">
                        <c:forEach items="${apps.detail.steps}" var="step">
                            <li class="fmdbcs-step">
                                <p class="fmdbcs-step-title">${step.index}. ${fn:escapeXml(step.when)}</p>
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
                    <p><a href="?">${fn:escapeXml(t['applications.back'])}</a></p>
                </div>
            </c:if>
            <h3 class="fmdbcs-subtitle">${fn:escapeXml(t['applications.mine'])}</h3>
            <c:choose>
                <c:when test="${empty apps.mine}"><p class="fmdbcs-notice">${fn:escapeXml(t['applications.none'])}</p></c:when>
                <c:otherwise>
                    <table class="fmdbcs-table" data-fmdbcs="mine">
                        <thead>
                            <tr>
                                <th scope="col">${fn:escapeXml(t['applications.reference'])}</th>
                                <th scope="col">${fn:escapeXml(t['applications.form'])}</th>
                                <th scope="col">${fn:escapeXml(t['applications.status'])}</th>
                                <th scope="col">${fn:escapeXml(t['applications.date'])}</th>
                            </tr>
                        </thead>
                        <tbody>
                            <c:forEach items="${apps.mine}" var="row">
                                <tr>
                                    <td><a href="${fn:escapeXml(row.link)}">${fn:escapeXml(row.ref)}</a></td>
                                    <td>${fn:escapeXml(row.form)}</td>
                                    <td>${fn:escapeXml(row.status)}</td>
                                    <td>${fn:escapeXml(row.date)}</td>
                                </tr>
                            </c:forEach>
                        </tbody>
                    </table>
                </c:otherwise>
            </c:choose>
            <c:if test="${apps.showWaiting}">
                <h3 class="fmdbcs-subtitle">${fn:escapeXml(t['applications.waiting'])}</h3>
                <c:choose>
                    <c:when test="${empty apps.waiting}"><p class="fmdbcs-notice">${fn:escapeXml(t['applications.noneWaiting'])}</p></c:when>
                    <c:otherwise>
                        <table class="fmdbcs-table" data-fmdbcs="waiting">
                            <thead>
                                <tr>
                                    <th scope="col">${fn:escapeXml(t['applications.reference'])}</th>
                                    <th scope="col">${fn:escapeXml(t['applications.form'])}</th>
                                    <th scope="col">${fn:escapeXml(t['applications.status'])}</th>
                                    <th scope="col">${fn:escapeXml(t['applications.date'])}</th>
                                    <th scope="col"><span class="fmdbcs-sr">${fn:escapeXml(t['applications.fill'])}</span></th>
                                </tr>
                            </thead>
                            <tbody>
                                <c:forEach items="${apps.waiting}" var="row">
                                    <tr>
                                        <td>${fn:escapeXml(row.ref)}</td>
                                        <td>${fn:escapeXml(row.form)}</td>
                                        <td>${fn:escapeXml(row.status)}</td>
                                        <td>${fn:escapeXml(row.date)}</td>
                                        <td><c:if test="${not empty row.link}"><a href="${fn:escapeXml(row.link)}">${fn:escapeXml(t['applications.fill'])}</a></c:if></td>
                                    </tr>
                                </c:forEach>
                            </tbody>
                        </table>
                    </c:otherwise>
                </c:choose>
            </c:if>
        </c:otherwise>
    </c:choose>
</section>
