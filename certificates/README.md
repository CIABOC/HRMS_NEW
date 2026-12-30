# Certificates the HRMS should trust

The HRMS fetches keys and tokens from the CIABOC SSO over HTTPS. When the SSO uses a certificate it made itself, put that
certificate here as `ciaboc-sso.crt` and restart the server:

    sudo docker compose restart backend

`deploy/install.sh` downloads it from `<SSO address>/certificate.crt` and asks you to compare its fingerprint with the one
on the SSO server. Only `*.crt` files are used. They are not kept in Git.
