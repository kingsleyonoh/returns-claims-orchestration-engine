package com.klevar.claims.workflow;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.klevar.claims.common.config.ClaimsRuntimeProperties;
import com.klevar.claims.common.http.EcosystemHttpClientFactory;

@Service
public class WorkflowEngineTriggerClient {

    private static final String API_KEY_HEADER = "X-API-Key";
    private static final Pattern SAFE_WORKFLOW_ID = Pattern.compile("\\A[A-Za-z0-9][A-Za-z0-9._-]{0,127}\\z");

    private final ClaimsRuntimeProperties.WorkflowEngine properties;
    private final RestClient restClient;

    @Autowired
    public WorkflowEngineTriggerClient(ClaimsRuntimeProperties runtimeProperties) {
        this(runtimeProperties.integrations().workflowEngine());
    }

    WorkflowEngineTriggerClient(ClaimsRuntimeProperties.WorkflowEngine properties) {
        this(properties, EcosystemHttpClientFactory.DEFAULT_CONNECT_TIMEOUT,
                EcosystemHttpClientFactory.DEFAULT_READ_TIMEOUT);
    }

    WorkflowEngineTriggerClient(ClaimsRuntimeProperties.WorkflowEngine properties,
            Duration connectTimeout, Duration readTimeout) {
        if (properties == null) {
            throw new IllegalArgumentException("workflow engine properties are required");
        }
        this.properties = properties;
        this.restClient = EcosystemHttpClientFactory.build(
                properties.url(), API_KEY_HEADER, properties.apiKey(), connectTimeout, readTimeout);
    }

    public TriggerResponse trigger(WorkflowTrigger trigger) {
        if (!Boolean.TRUE.equals(properties.enabled())) {
            throw new IllegalStateException("workflow engine integration is disabled");
        }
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
            return requireWorkflowId(properties.deadlineEscalationId(), "deadlineEscalationId");
        }
        if ("resolution_action".equals(normalized)) {
            return requireWorkflowId(properties.resolutionActionId(), "resolutionActionId");
        }
        throw new IllegalArgumentException("Unsupported workflow trigger type");
    }

    private String workflowPath(String workflowId) {
        if (workflowId == null || workflowId.isBlank()
                || workflowId.contains("..")
                || !SAFE_WORKFLOW_ID.matcher(workflowId).matches()) {
            throw new IllegalArgumentException("workflowId contains invalid path characters");
        }
        return "/api/workflows/" + workflowId + "/executions";
    }

    private static String requireWorkflowId(String value, String field) {
        if (!hasText(value)) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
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
