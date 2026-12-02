FROM php:8.2-apache

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates libcurl4-openssl-dev \
    && docker-php-ext-install bcmath curl \
    && rm -rf /var/lib/apt/lists/*

RUN { \
      echo 'display_errors=Off'; \
      echo 'log_errors=On'; \
      echo 'expose_php=Off'; \
      echo 'max_execution_time=10'; \
      echo 'default_socket_timeout=8'; \
      echo 'memory_limit=64M'; \
      echo 'post_max_size=1M'; \
      echo 'upload_max_filesize=1M'; \
    } > /usr/local/etc/php/conf.d/meting-search.ini

RUN sed -ri 's@CustomLog .* combined@CustomLog /dev/null combined@' /etc/apache2/sites-available/000-default.conf

WORKDIR /var/www/html
COPY index.php ./index.php
COPY src/meting.php ./src/meting.php
COPY LICENSE.fork /usr/share/doc/meting-search/LICENSE.blogink-lab
COPY LICENSE.Meting /usr/share/doc/meting-search/LICENSE.metowolf

EXPOSE 80
