// A receiver of Postfly's deliveries, in Go, with nothing but the standard library:
//
//	POSTFLY_SIGNING_SECRET=<the signing secret of the destination> go run receiver.go
//
// It checks that each request comes from Postfly (Postfly-Signature), and does the work of a
// delivery once, however often Postfly sends it (Idempotency-Key). What it rests on:
// https://postfly.org/docs/deliveries#checking-that-a-request-comes-from-postfly
// https://postfly.org/docs/deliveries#handling-a-delivery-once
package main

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"
)

// How old a signature may be, in seconds. A request that was recorded cannot be sent later.
const maxAgeSeconds = 300

var seconds = regexp.MustCompile(`^[0-9]{1,15}$`)

// isFromPostfly says whether Postfly signed this body. The header is t=<seconds>,v1=<hex>: v1 is
// the HMAC-SHA256, in lower-case hex, of t as it stands in the header, a dot, and the bytes of
// the body as they arrived, with the signing secret of the destination as the key.
func isFromPostfly(secret, header string, body []byte, now time.Time) bool {
	var t, v1 string
	for _, part := range strings.Split(header, ",") {
		name, value, found := strings.Cut(part, "=")
		if found && name == "t" {
			t = value
		} else if found && name == "v1" {
			v1 = value
		}
	}
	if !seconds.MatchString(t) {
		return false
	}
	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write([]byte(t + "."))
	mac.Write(body)
	expected := hex.EncodeToString(mac.Sum(nil))
	signedAt, _ := strconv.ParseInt(t, 10, 64)
	age := now.Unix() - signedAt
	inTime := age <= maxAgeSeconds && age >= -maxAgeSeconds
	// hmac.Equal takes as long whatever the values are.
	return hmac.Equal([]byte(expected), []byte(v1)) && inTime
}

// work is the work of a delivery. Read the body and act on the event here, after the check.
func work(key string, body []byte) error {
	fmt.Printf("handled %s (%d bytes)\n", key, len(body))
	return nil
}

type receiver struct {
	secret string
	// One delivery at a time, so that two attempts of a delivery cannot both do its work.
	mu sync.Mutex
	// The keys of the deliveries that were handled. They are in memory in this example. Keep
	// them in your database, in the transaction that does the work: they then outlive a restart,
	// and work that fails leaves no key behind, so that the next attempt does it.
	handled map[string]bool
}

func (r *receiver) ServeHTTP(w http.ResponseWriter, req *http.Request) {
	// The body as it arrived, before anything parses it: the signature is of these bytes.
	body, err := io.ReadAll(req.Body)
	if err != nil {
		answer(w, http.StatusBadRequest, "The body could not be read.")
		return
	}
	if !isFromPostfly(r.secret, req.Header.Get("Postfly-Signature"), body, time.Now()) {
		answer(w, http.StatusUnauthorized, "The signature does not match.")
		return
	}
	// A test request from the page of the destination carries no event.
	if req.Header.Get("Postfly-Test") == "true" {
		answer(w, http.StatusOK, "The test request arrived.")
		return
	}
	key := req.Header.Get("Idempotency-Key")
	if key == "" {
		answer(w, http.StatusBadRequest, "The request has no Idempotency-Key.")
		return
	}

	r.mu.Lock()
	defer r.mu.Unlock()
	if r.handled[key] {
		answer(w, http.StatusOK, "This delivery was handled before.")
		return
	}
	if err := work(key, body); err != nil {
		// An answer of 5xx, and Postfly tries the delivery again later.
		answer(w, http.StatusInternalServerError, "The work failed.")
		return
	}
	r.handled[key] = true
	answer(w, http.StatusOK, "Handled.")
}

func answer(w http.ResponseWriter, status int, text string) {
	w.Header().Set("Content-Type", "text/plain; charset=utf-8")
	w.WriteHeader(status)
	fmt.Fprintln(w, text)
}

func main() {
	secret := os.Getenv("POSTFLY_SIGNING_SECRET")
	if secret == "" {
		log.Fatal("Set POSTFLY_SIGNING_SECRET to the signing secret of the destination.")
	}
	port := os.Getenv("PORT")
	if port == "" {
		port = "3000"
	}
	log.Fatal(http.ListenAndServe(":"+port, &receiver{secret: secret, handled: map[string]bool{}}))
}
