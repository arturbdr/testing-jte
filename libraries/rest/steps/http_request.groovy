package rest.steps

/**
 * Generic HTTP request utility for making API calls
 *
 * Usage:
 *   def response = http_request(
 *     method: "POST",
 *     url: "https://api.example.com/endpoint",
 *     headers: [
 *       "Content-Type": "application/json",
 *       "Authorization": "Bearer ${token}"
 *     ],
 *     body: '{"key": "value"}'
 *   )
 *
 * Returns:
 *   [statusCode: 201, body: "response content"]
 */

def call(Map params) {
  // Validate required parameters
  if (!params.method) {
    error "http_request: 'method' parameter is required"
  }
  if (!params.url) {
    error "http_request: 'url' parameter is required"
  }

  // Set defaults
  String method = params.method.toUpperCase()
  String url = params.url
  Map headers = params.headers ?: [:]
  String body = params.body ?: ""

  podTemplate(
    showRawYaml: false,
    activeDeadlineSeconds: 3000,
    containers: [
      containerTemplate(
        name: "curl",
        image: "curlimages/curl:latest",
        command: "sleep",
        args: "99d",
        resourceLimitMemory: "512Mi",
        resourceRequestMemory: "256Mi"
      )
    ]
  ) {
    node(POD_LABEL) {
      properties([
        disableConcurrentBuilds(abortPrevious: true)
      ])
      return makeHttpRequest(method, url, headers, body)
    }
  }
}

Map makeHttpRequest(String method, String url, Map headers, String body) {
  container(name: "curl") {
    echo "Making HTTP request: ${method} ${url}"

    // Write body to file if present to avoid command injection
    if (method in ["POST", "PUT", "PATCH"] && body) {
      writeFile file: "/tmp/request_body.json", text: body
    }

    // Build and execute curl command
    String curlCmd = buildCurlCommand(method, url, headers, body)
    Map response = executeHttpRequest(curlCmd)

    echo "HTTP Response: ${response.statusCode}"
    return response
  }
}

String buildCurlCommand(String method, String url, Map headers, String body) {
  List<String> curlCmd = ["curl", "-s", "-w", "\\n%{http_code}"]

  // Add method
  curlCmd.add("-X")
  curlCmd.add(method)

  // Add headers - properly escape quotes to prevent injection
  headers.each { key, value ->
    curlCmd.add("-H")
    // Escape quotes in header values to prevent command injection
    String escapedValue = value.toString().replace('"', '\\"').replace("'", "'\"'\"'")
    curlCmd.add("${key}: ${escapedValue}")
  }

  // Add body for methods that support it - use file to avoid injection
  if (method in ["POST", "PUT", "PATCH"] && body) {
    curlCmd.add("-d")
    curlCmd.add("@/tmp/request_body.json")
  }

  // Add URL
  curlCmd.add(url)

  return curlCmd.join(" ")
}

Map executeHttpRequest(String curlCmd) {
  // Execute curl command
  String output = sh(
    script: curlCmd,
    returnStdout: true
  )

  // Parse response - curl output format is: response_body\nhttp_code
  String[] lines = output.trim().split('\n')
  Integer statusCode = lines[-1] as Integer
  String responseBody = lines.size() > 1 ? lines[0..-2].join('\n') : ""

  return [
    statusCode: statusCode,
    body      : responseBody
  ]
}
