const searchForm = document.querySelector("#search-form");
const queryInput = document.querySelector("#query");
const tagsInput = document.querySelector("#tags");
const pageSizeInput = document.querySelector("#page-size");
const resultsElement = document.querySelector("#results");
const summaryElement = document.querySelector("#result-summary");
const queryTimeElement = document.querySelector("#query-time");
const messageElement = document.querySelector("#message");
const paginationElement = document.querySelector("#pagination");
const pageLabelElement = document.querySelector("#page-label");
const previousButton = document.querySelector("#previous-page");
const nextButton = document.querySelector("#next-page");
const healthElement = document.querySelector("#health-status");
const documentForm = document.querySelector("#document-form");
const documentMessage = document.querySelector("#document-message");

let currentPage = 1;
let totalPages = 0;

function setMessage(text) {
    messageElement.textContent = text;
    messageElement.hidden = !text;
}

async function responseError(response) {
    let detail = `Request failed (${response.status})`;
    try {
        const body = await response.json();
        if (body.message) {
            detail = body.message;
        }
    } catch {
        // Keep the HTTP status message when the server response isn't JSON.
    }
    return detail;
}

function appendHighlightedSnippet(container, snippet) {
    const parts = snippet.split(/(<\/?B>)/gi);
    let highlighted = false;

    for (const part of parts) {
        if (part.toUpperCase() === "<B>") {
            highlighted = true;
        } else if (part.toUpperCase() === "</B>") {
            highlighted = false;
        } else if (part) {
            if (highlighted) {
                const mark = document.createElement("mark");
                mark.textContent = part;
                container.append(mark);
            } else {
                container.append(document.createTextNode(part));
            }
        }
    }
}

function createResultCard(result) {
    const card = document.createElement("article");
    card.className = "result-card";

    const topline = document.createElement("div");
    topline.className = "result-topline";
    const identity = document.createElement("div");

    const title = document.createElement("h3");
    title.className = "result-title";
    title.textContent = result.title;
    const id = document.createElement("p");
    id.className = "result-id";
    id.textContent = result.id;
    identity.append(title, id);

    const score = document.createElement("span");
    score.className = "score";
    score.textContent = `BM25 ${Number(result.score).toFixed(3)}`;
    score.title = "Lucene relevance score; useful for ranking this query, not a probability";
    topline.append(identity, score);

    const snippet = document.createElement("p");
    snippet.className = "snippet";
    appendHighlightedSnippet(snippet, result.snippet || "");

    const bottomline = document.createElement("div");
    bottomline.className = "result-bottomline";
    const tagList = document.createElement("div");
    tagList.className = "tag-list";
    for (const tag of result.tags || []) {
        const tagElement = document.createElement("span");
        tagElement.className = "tag";
        tagElement.textContent = tag;
        tagList.append(tagElement);
    }

    const metadata = document.createElement("div");
    metadata.className = "result-bottomline";
    const updated = document.createElement("time");
    updated.className = "updated-at";
    if (result.updatedAt) {
        updated.dateTime = result.updatedAt;
        const date = new Date(result.updatedAt);
        updated.textContent = Number.isNaN(date.getTime()) ? result.updatedAt : `Updated ${date.toLocaleDateString()}`;
    }

    const removeButton = document.createElement("button");
    removeButton.className = "delete-button";
    removeButton.type = "button";
    removeButton.textContent = "Delete";
    removeButton.addEventListener("click", () => deleteDocument(result.id));

    metadata.append(updated, removeButton);
    bottomline.append(tagList, metadata);
    card.append(topline, snippet, bottomline);
    return card;
}

function renderResults(response) {
    resultsElement.replaceChildren();
    totalPages = response.totalPages;
    summaryElement.textContent = `${response.totalHits.toLocaleString()} matching document${response.totalHits === 1 ? "" : "s"}`;
    queryTimeElement.textContent = `${response.queryTimeMs} ms`;

    if (response.results.length === 0) {
        const empty = document.createElement("div");
        empty.className = "empty-state";
        empty.textContent = "No matches found. Try a broader query or different tags.";
        resultsElement.append(empty);
    } else {
        for (const result of response.results) {
            resultsElement.append(createResultCard(result));
        }
    }

    paginationElement.hidden = totalPages <= 1;
    pageLabelElement.textContent = `Page ${response.page} of ${totalPages}`;
    previousButton.disabled = response.page <= 1;
    nextButton.disabled = response.page >= totalPages;
}

async function runSearch(page = 1) {
    const query = queryInput.value.trim();
    if (!query) {
        queryInput.focus();
        return;
    }

    currentPage = page;
    setMessage("");
    summaryElement.textContent = "Searching…";
    queryTimeElement.textContent = "";
    resultsElement.replaceChildren();

    const parameters = new URLSearchParams({
        q: query,
        page: String(currentPage),
        pageSize: pageSizeInput.value
    });
    const tags = tagsInput.value.split(",").map((tag) => tag.trim()).filter(Boolean);
    if (tags.length > 0) {
        parameters.set("tags", tags.join(","));
    }

    try {
        const response = await fetch(`/api/search?${parameters.toString()}`);
        if (!response.ok) {
            throw new Error(await responseError(response));
        }
        renderResults(await response.json());
    } catch (error) {
        summaryElement.textContent = "Search could not be completed.";
        setMessage(error.message || "Unable to reach the search service.");
        paginationElement.hidden = true;
    }
}

async function checkHealth() {
    try {
        const response = await fetch("/api/health");
        if (!response.ok) {
            throw new Error("Index unavailable");
        }
        const health = await response.json();
        healthElement.textContent = `${health.numDocs.toLocaleString()} documents indexed`;
        healthElement.classList.add("is-up");
        healthElement.classList.remove("is-down");
    } catch {
        healthElement.textContent = "Index unavailable";
        healthElement.classList.add("is-down");
        healthElement.classList.remove("is-up");
    }
}

async function deleteDocument(id) {
    if (!window.confirm(`Delete document "${id}" from the index?`)) {
        return;
    }
    try {
        const response = await fetch(`/api/documents/${encodeURIComponent(id)}`, { method: "DELETE" });
        if (!response.ok) {
            throw new Error(await responseError(response));
        }
        await checkHealth();
        await runSearch(currentPage);
    } catch (error) {
        setMessage(error.message || "Unable to delete the document.");
    }
}

searchForm.addEventListener("submit", (event) => {
    event.preventDefault();
    runSearch(1);
});

tagsInput.addEventListener("change", () => {
    if (queryInput.value.trim()) {
        runSearch(1);
    }
});

pageSizeInput.addEventListener("change", () => {
    if (queryInput.value.trim()) {
        runSearch(1);
    }
});

previousButton.addEventListener("click", () => {
    if (currentPage > 1) {
        runSearch(currentPage - 1);
    }
});

nextButton.addEventListener("click", () => {
    if (currentPage < totalPages) {
        runSearch(currentPage + 1);
    }
});

documentForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    documentMessage.textContent = "";
    documentMessage.classList.remove("is-error");

    const formData = new FormData(documentForm);
    const tags = String(formData.get("tags") || "")
        .split(",")
        .map((tag) => tag.trim())
        .filter(Boolean);
    const payload = {
        id: String(formData.get("id") || "").trim(),
        title: String(formData.get("title") || "").trim(),
        body: String(formData.get("body") || ""),
        tags
    };

    try {
        const response = await fetch("/api/documents", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(payload)
        });
        if (!response.ok) {
            throw new Error(await responseError(response));
        }
        documentMessage.textContent = "Saved. The document is searchable now.";
        documentForm.reset();
        await checkHealth();
        if (queryInput.value.trim()) {
            await runSearch(1);
        }
    } catch (error) {
        documentMessage.textContent = error.message || "Unable to save the document.";
        documentMessage.classList.add("is-error");
    }
});

checkHealth();
queryInput.value = "lucene";
runSearch(1);
