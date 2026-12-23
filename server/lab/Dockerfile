FROM ubuntu:24.04
ARG GUNICORN=20.1.0-6ubuntu0.1
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    gunicorn=$GUNICORN python3-gunicorn=$GUNICORN nginx apksigner aapt default-jre-headless sudo \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --user-group --no-create-home netscan \
    && useradd --system -g netscan --no-create-home netscan-web \
    && useradd --create-home treenota
COPY netscan_admin.py test_release.py /opt/netscan/
COPY deploy/*.py deploy/*.nginx deploy/*.sudoers deploy/certificate.sha256 /opt/netscan/deploy/
COPY lab/run.py /opt/netscan/lab/
WORKDIR /opt/netscan
RUN sed -i 's/\r$//' *.py deploy/*.* lab/run.py \
    && install -d -m 2750 -o netscan -g netscan /var/lib/netscan \
    && install -d /etc/netscan \
    && install -m 644 deploy/certificate.sha256 /etc/netscan/ \
    && install -m 755 netscan_admin.py /usr/local/bin/netscan-admin \
    && install -m 440 deploy/netscan.sudoers /etc/sudoers.d/netscan \
    && visudo -cf /etc/sudoers.d/netscan \
    && python3 -m unittest && (cd deploy && python3 -m unittest)
CMD ["/usr/bin/python3","-B","-u","lab/run.py"]
