#!/bin/bash
# Makes a throwaway authority plus two certificates: one with the college's name, one without.
set -e
export MSYS_NO_PATHCONV=1
cd "$1"
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -keyout ca.key -out ca.pem -subj "/CN=wifi-iiitk test CA" \
  -addext "basicConstraints=critical,CA:TRUE" -addext "keyUsage=critical,keyCertSign,cRLSign" 2>/dev/null
for name in college:*.iiitkottayam.ac.in impostor:*.example.com; do
  file=${name%%:*}; host=${name#*:}
  openssl req -newkey rsa:2048 -nodes -keyout "$file.key" -out "$file.csr" -subj "/CN=$file" 2>/dev/null
  printf 'subjectAltName=DNS:%s\nextendedKeyUsage=serverAuth\n' "$host" >"$file.ext"
  openssl x509 -req -in "$file.csr" -CA ca.pem -CAkey ca.key -CAcreateserial -days 2 -extfile "$file.ext" -out "$file.pem" 2>/dev/null
done
