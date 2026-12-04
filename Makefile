IMAGE ?= yubi-bond-engine:1.0.0
PORT  ?= 8080
# Run as the host user so files written to ./out are owned by you (Linux); harmless elsewhere.
DOCKER_USER := $(shell id -u 2>/dev/null):$(shell id -g 2>/dev/null)
ARGS ?=

.PHONY: build run serve test local-test clean

build:
	docker build -t $(IMAGE) .

## One command: build the image, price sample/ data, run the 100k stress test + benchmark -> ./out
run: build
	mkdir -p out
	docker run --rm --user $(DOCKER_USER) -v "$(CURDIR)/out:/app/out" $(IMAGE) evaluate $(ARGS)

## REST API + web UI on http://localhost:$(PORT) (Swagger: /swagger-ui.html)
serve: build
	docker run --rm -p $(PORT):8080 $(IMAGE) serve

## Full test suite (unit + Spring integration) inside the build container
test:
	docker build --target test -t $(IMAGE)-test .

## Same suite with a local JDK 21 + Maven 3.9
local-test:
	mvn -B verify

clean:
	rm -rf target out
