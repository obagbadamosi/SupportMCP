# Support MCP Server

An MCP server for support engineers. 
Integrates with ticket management tools and CRMs (Zendesk, JIRA, Salesforce**) and provides fuzzy search (with Lucene) across products' documentation, source code, samples, and known issues.

** - Salesforce planned. 

## Features

- **Zendesk Integration** - Search tickets, view details with comments, find similar resolved tickets
- **Jira Integration** - Search issues by JQL, retrieve issue details, inspect project field schemas
- **Documentation Search** - Lucene-based fuzzy search across guides, source code, samples, and known issues
- **PII Redaction** - Automatic redaction of emails, IPs, credit cards, license keys, and URL tokens
- **Multi-Product Support** - Per-product configuration with separate paths and Zendesk tags
- **MCP Resources** - Serves CLAUDE.md instructions as an MCP resource

## Quick Start

### Requirements

- Java 21
- Gradle 8.14 (bundled via the `./gradlew` wrapper — no separate install required)

### Usage

1. Build the server JAR:

   This produces `build/libs/support-mcp.jar`.

2. Edit `src/main/resources/application-local.yaml` with your product paths and Zendesk/Jira credentials. It ships as a template with empty values.

   > **Note:** `application-local.yaml` is tracked in this repo only as an empty template. Once you add real credentials or keys, add `src/main/resources/application-local.yaml` to your local `.gitignore` so your local config are never committed.

3. Register the server with your MCP client using the stdio transport. Add the `-Dspring.config.additional-location` JVM arg pointing at your `application-local.yaml` so the server loads your external config (without it, Spring uses the copy bundled into the JAR at build time).


## Available Tools

| Tool | Description |
|------|-------------|
| `think` | Plan investigation approach before calling other tools |
| `list_products` | List all available products with their details |
| `search_guides` | Search documentation using fuzzy matching |
| `get_guide` | Retrieve full content of a documentation file |
| `search_source` | Search source code using fuzzy matching |
| `get_source_file` | Retrieve full content of a source file |
| `search_known_issues` | Search known issues and bug reports |
| `get_known_issue` | Retrieve full content of a known issue |
| `search_samples` | Search sample/example code |
| `get_sample_file` | Retrieve full content of a sample file |
| `refresh_index` | Re-index all documentation, source code, samples, and known issues |
| `search_tickets` | Search Zendesk tickets |
| `get_ticket` | Get full ticket details including comments (PII redacted) |
| `find_similar_tickets` | Find resolved tickets similar to a given issue |
| `jira_search_issues` | Search Jira issues using JQL |
| `jira_get_issue` | Get full Jira issue details including comments |
| `jira_get_create_fields` | Inspect a Jira project's field schema |
