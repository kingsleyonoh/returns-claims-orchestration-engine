package com.klevar.claims.workflow;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;

@Service
public class WorkflowEngineTriggerClient {

    private final ClaimsRuntimeProperties.WorkflowEngine properties;
    private final RestClient restClient;

    @Autowired
    public WorkflowEngineTriggerClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().workflowEngine());
    }

    WorkflowEngineTriggerClient(ClaimsRuntimeProperties.WorkflowEngine properties) {
        if (properties == null) {
            throw new IllegalArgumentException("workflow engine properties are required");
        }
        this.properties = properties;
        RestClient.Builder builder = RestClient.builder()
                .requestFactory(new SimpleClientHttpRequestFactory())
                .baseUrl(trimTrailingSlash(properties.url()));
        if (hasText(properties.apiKey())) {
            builder.defaultHeader("X-API-Key", properties.apiKey());
        }
        this.restClient = builder.build();
    }

    public TriggerResponse trigger(WorkflowTrigger trigger) {
        if (trigger == null) {
            throw new IllegalArgumentException("trigger is required");
        }
        TriggerResponse response = restClient.post()
                .uri(workflowPath(workflowId(trigger.triggerType())))
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody(trigger))
                .retrieve()
                .body(TriggerResponse.class);
        return response == null ? new TriggerResponse(null, null) : response;
    }

    private Map<String, Object> requestBody(WorkflowTrigger trigger) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("trigger_type", trigger.triggerType());
        body.put("case_id", trigger.caseId().toString());
        body.put("payload", trigger.payload());
        return body;
    }

    private String workflowId(String triggerType) {
        String normalized = requireText(triggerType, "triggerType");
        if ("deadline_escalation".equals(normalized)) {
            return requireText(properties.deadlineEscalationId(), "deadlineEscalationId");
        }
        if ("resolution_action".equals(normalized)) {
            return requireText(properties.resolutionActionId(), "resolutionActionId");
        }
        throw new IllegalArgumentException("Unsupported workflow trigger type");
    }

    private String workflowPath(String workflowId) {
        if (workflowId.startsWith("/")) {
            return workflowId;
        }
        return "/api/workflows/" + workflowId + "/executions";
    }

    private static String trimTrailingSlash(String url) {
        if (!hasText(url)) {
            throw new IllegalArgumentException("workflow engine url is required");
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String requireText(String value, String field) {
        if (!hasText(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.strip();
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public record TriggerResponse(String executionId, String externalExecutionId) {

        String resolvedExecutionId() {
            return hasText(executionId) ? executionId : externalExecutionId;
        }
    }
}
