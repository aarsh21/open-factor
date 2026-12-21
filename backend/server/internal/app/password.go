package app

import (
	"bufio"
	"crypto/subtle"
	"errors"
	"fmt"
	"io"
	"os"
	"strings"

	"golang.org/x/term"

	"github.com/aarsh21/open-factor/backend/server/internal/auth"
)

const passwordReadLimit = 4096

// readPassword prompts on a terminal without echo, or reads one line from a
// pipe. Prompts go to promptOut so piped input stays quiet and stdout stays
// machine-friendly.
func readPassword(in io.Reader, promptOut io.Writer, prompt string, confirm bool) (string, error) {
	if file, ok := in.(*os.File); ok && term.IsTerminal(int(file.Fd())) {
		first, err := readTerminalPassword(file, promptOut, prompt)
		if err != nil {
			return "", err
		}
		if len(first) == 0 {
			return "", auth.ErrInvalidPassword
		}
		if confirm {
			second, err := readTerminalPassword(file, promptOut, "Confirm password: ")
			if err != nil {
				return "", err
			}
			if subtle.ConstantTimeCompare(first, second) != 1 {
				return "", errors.New("passwords do not match")
			}
		}
		return string(first), nil
	}

	reader := bufio.NewReader(io.LimitReader(in, passwordReadLimit))
	line, err := reader.ReadString('\n')
	if err != nil && !errors.Is(err, io.EOF) {
		return "", fmt.Errorf("read password: %w", err)
	}
	value := strings.TrimRight(line, "\r\n")
	if value == "" {
		return "", auth.ErrInvalidPassword
	}
	if len(value) > 1024 {
		return "", auth.ErrInvalidPassword
	}
	return value, nil
}

func readTerminalPassword(file *os.File, promptOut io.Writer, prompt string) ([]byte, error) {
	fmt.Fprint(promptOut, prompt)
	value, err := term.ReadPassword(int(file.Fd()))
	fmt.Fprintln(promptOut)
	if err != nil {
		return nil, fmt.Errorf("read password: %w", err)
	}
	if len(value) > 1024 {
		return nil, auth.ErrInvalidPassword
	}
	return value, nil
}
