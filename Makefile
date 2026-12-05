# One command: `make run` builds the image (tests run inside the build) and runs the full pipeline.
# Results land in ./out (report.html, metrics.json, verdicts.jsonl, review_queue.jsonl).
IMAGE := callguard:1.0.0

.PHONY: run build test local serve clean

run: build
	mkdir -p out data
	docker run --rm --user $$(id -u):$$(id -g) -v "$$(pwd)/out:/app/out" -v "$$(pwd)/data:/app/data" $(IMAGE) all

build:
	docker build -t $(IMAGE) .

serve: build
	docker run --rm -p 8080:8080 -v "$$(pwd)/out:/app/out" $(IMAGE) serve --port 8080

# Without Docker: needs only Java 21 (the Maven Wrapper downloads Maven 3.9.9 itself)
test:
	./mvnw -B test

local:
	./mvnw -B -q package
	java -jar target/callguard.jar all

clean:
	rm -rf target out data
