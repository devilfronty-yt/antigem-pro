FROM ghcr.io/ggml-org/llama.cpp:server

# Port 7860 is required by HuggingFace Spaces
ENV PORT=7860
ENV MODEL_URL="https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf"
ENV MODEL_FILE="/models/model.gguf"

RUN mkdir -p /models && \
    apt-get update && apt-get install -y --no-install-recommends curl ca-certificates && \
    curl -L "$MODEL_URL" -o "$MODEL_FILE" && \
    rm -rf /var/lib/apt/lists/*

EXPOSE 7860

ENTRYPOINT ["/bin/sh", "-c", "/app/llama-server -m $MODEL_FILE --host 0.0.0.0 --port $PORT -c 4096 -t 2"]
