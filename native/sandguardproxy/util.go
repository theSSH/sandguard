package sandguardproxy

import (
	"errors"
	"fmt"
	"io"
	"log"
	"net"
	"sync"
)

var (
	logMu     sync.Mutex
	logSink   Logger
	logPrefix = "sandguard: "
)

// Logger receives tunnel diagnostics. The Android app implements it to mirror
// wireguard-go's output into logcat and into the in-app session log.
type Logger interface {
	Log(message string)
}

// SetLogger installs a log sink. Passing nil restores the standard logger.
func SetLogger(l Logger) {
	logMu.Lock()
	defer logMu.Unlock()
	logSink = l
}

func logf(format string, args ...any) {
	logMu.Lock()
	sink := logSink
	logMu.Unlock()
	if sink == nil {
		log.Printf(logPrefix+format, args...)
		return
	}
	sink.Log(fmt.Sprintf(logPrefix+format, args...))
}

// pipe copies both directions until either side is done, then tears the pair
// down so neither goroutine outlives the connection.
func pipe(a, b net.Conn) {
	var wg sync.WaitGroup
	wg.Add(2)
	copyThenHalfClose := func(dst, src net.Conn) {
		defer wg.Done()
		_, _ = io.Copy(dst, src)
		if closer, ok := dst.(interface{ CloseWrite() error }); ok {
			_ = closer.CloseWrite()
			return
		}
		_ = dst.Close()
	}
	go copyThenHalfClose(a, b)
	go copyThenHalfClose(b, a)
	wg.Wait()
}

func isTemporary(err error) bool {
	var netErr net.Error
	return errors.As(err, &netErr) && netErr.Timeout()
}
